package com.streamflixreborn.streamflix.utils

import android.animation.ValueAnimator
import android.graphics.Color
import com.streamflixreborn.streamflix.R
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.leanback.widget.BaseGridView
import android.graphics.Outline
import android.graphics.Rect
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.widget.ImageView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.doOnLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import androidx.leanback.widget.HorizontalGridView
import kotlinx.coroutines.*
import java.lang.ref.WeakReference

/** One official embedded trailer at a time; no provider playback or URL discovery. */
internal class FocusTrailerPreview(
    private val root: ConstraintLayout,
    private val poster: ImageView,
    private val fixedGrid: Boolean = false,
    private val featured: Boolean = false,
) : View.OnAttachStateChangeListener, DefaultLifecycleObserver {
    companion object {
        private var active: WeakReference<FocusTrailerPreview>? = null
        fun roundPoster(view: ImageView, topOnly: Boolean = false) {
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    val radius = 12f*v.resources.displayMetrics.density
                    outline.setRoundRect(0,0,v.width,v.height + if (topOnly) radius.toInt()+1 else 0,radius)
                }
            }
            view.clipToOutline = true
        }
    }

    private val prefs = PreferenceManager.getDefaultSharedPreferences(root.context)
    private var owner: LifecycleOwner? = null
    private var job: Job? = null
    private var player: WebView? = null
    private var frame: FrameLayout? = null
    private var frameContent: FrameLayout? = null
    private var placeholder: ImageView? = null
    private var overlayRow: RecyclerView? = null
    private var horizontalRow: HorizontalGridView? = null
    private var oldScrollStrategy: Int? = null
    private val hidden = mutableListOf<Pair<View,Int>>()
    private val faded = mutableListOf<Pair<View,Float>>()
    private val moved = mutableListOf<Triple<View,Float,Float>>()
    private var oldClipChildren: Boolean? = null
    private var oldClipPadding: Boolean? = null
    private var savedBackground: android.graphics.drawable.Drawable? = null
    private var backgroundSaved = false
    private var savedForeground: android.graphics.drawable.Drawable? = null
    private val overlayScroll = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            if ((dx != 0 || dy != 0) && overlayRow === recyclerView) stop(false)
        }
    }
    private var animator: ValueAnimator? = null
    private var key: String? = null
    private var lookup: (suspend () -> String?)? = null
    private var normalWidth = 0
    private var initialWidth = ViewGroup.LayoutParams.WRAP_CONTENT
    private var generation = 0
    private var enabledOnHome = false

    init {
        root.addOnAttachStateChangeListener(this)
        if (featured) poster.foreground = FeaturedArtworkFade() else roundPoster(poster,topOnly = true)
    }

    fun bind(identity: String, onHome: Boolean, findTrailer: suspend () -> String?) {
        val changed = key != identity || enabledOnHome != onHome
        if (changed) stop(false)
        key = identity
        enabledOnHome = onHome
        lookup = findTrailer
        if (onHome && !fixedGrid && !featured) {
            val h = (TrailerPreviewPolicy.posterHeight(prefs.getInt(TrailerPreviewPolicy.POSTER_HEIGHT,220)) *
                root.resources.displayMetrics.density).toInt()
            if (poster.layoutParams.height != h) {
                poster.layoutParams = poster.layoutParams.apply { height = h }
            }
        }
        if (changed && root.hasFocus()) onFocus(true)
    }

    val isShowing: Boolean get() = frame != null || player != null || normalWidth > 0

    fun beforeDirectionalKey(event: android.view.KeyEvent) {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.keyCode in listOf(
            android.view.KeyEvent.KEYCODE_DPAD_LEFT,android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
            android.view.KeyEvent.KEYCODE_DPAD_UP,android.view.KeyEvent.KEYCODE_DPAD_DOWN)) {
            // Restore real layout positions before Android chooses the next focus target.
            if (isShowing) stop(false)
        }
    }

    fun onFocus(focused: Boolean) {
        if (!focused) { stop(true); return }
        if (!enabledOnHome || !prefs.getBoolean(TrailerPreviewPolicy.ENABLED,true)) return
        if (job?.isActive == true || player != null) return
        val lifecycleOwner = root.findViewTreeLifecycleOwner() ?: return
        owner?.lifecycle?.removeObserver(this)
        owner = lifecycleOwner
        lifecycleOwner.lifecycle.addObserver(this)
        val token = ++generation
        job = lifecycleOwner.lifecycleScope.launch {
            delay(TrailerPreviewPolicy.delayMillis(prefs.getInt(TrailerPreviewPolicy.DELAY,3000)))
            if (!eligible(token)) return@launch
            val finder = lookup ?: return@launch
            val id = try { withTimeoutOrNull(12000) { withContext(Dispatchers.IO) { finder() } } }
                     catch (e: CancellationException) { throw e }
                     catch (_: Exception) { null } ?: return@launch
            if (!eligible(token) || !id.matches(Regex("[A-Za-z0-9_-]{11}"))) return@launch
            val row = root.parent as? RecyclerView ?: return@launch
            val density = root.resources.displayMetrics.density
            if (root.height < (206 * density).toInt() || root.width <= 0) return@launch
            active?.get()?.takeIf { it !== this@FocusTrailerPreview }?.stop(false)
            active = WeakReference(this@FocusTrailerPreview)
            if (featured) { startPlayer(id,token); return@launch }
            val gap = if (row is BaseGridView) row.horizontalSpacing else gridGap(row)
            val width = TrailerPreviewPolicy.expandedWidth(root.width,gap)
            val desiredLeft = TrailerPreviewPolicy.previewLeft(root.left,root.width,gap,row.paddingLeft,row.width-row.paddingRight)
            if (fixedGrid || row !is HorizontalGridView || desiredLeft != root.left || root.left + width > row.width - row.paddingRight) {
                beginGridPreview(row,gap,token,id)
            } else {
                normalWidth = root.width
                initialWidth = root.layoutParams.width
                horizontalRow = row
                oldScrollStrategy = row.focusScrollStrategy
                row.focusScrollStrategy = BaseGridView.FOCUS_SCROLL_ITEM
                attachCardFrame()
                widthTo(width,token) {
                    if (eligible(token)) root.post {
                        if (eligible(token)) startPlayer(id,token)
                        else stop(false)
                    }
                }
            }
        }
    }

    private fun eligible(token: Int): Boolean =
        generation == token && enabledOnHome && root.isAttachedToWindow &&
            root.hasWindowFocus() && root.hasFocus() && root.isShown &&
            owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true

    private fun widthTo(width: Int, token: Int, done: () -> Unit) {
        animator?.cancel()
        val from = root.width.takeIf { it > 0 } ?: normalWidth
        animator = ValueAnimator.ofInt(from,width).apply {
            duration = 380
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                if (generation == token) {
                    root.layoutParams = root.layoutParams.apply { this.width = it.animatedValue as Int }
                }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!cancelled && generation == token) done()
                }
            })
            start()
        }
    }

    private fun visibleEnough(view: View): Boolean {
        val r = Rect()
        return view.width > 0 && view.height > 0 && view.getGlobalVisibleRect(r) &&
            r.width().toLong()*r.height()*2 > view.width.toLong()*view.height
    }

    private fun dp(value: Int): Int = (value * root.resources.displayMetrics.density).toInt()
    private fun gridGap(row: RecyclerView): Int {
        val neighbors = (0 until row.childCount).mapNotNull { row.getChildAt(it) }
            .filter { it !== root && kotlin.math.abs(it.top - root.top) < dp(8) }
        return neighbors.map { if(it.left > root.left) it.left-root.right else root.left-it.right }
            .filter { it >= 0 }.minOrNull() ?: dp(10)
    }

    private class FeaturedArtworkFade : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val shade = Color.rgb(20,28,37)
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            val x = b.width() * 0.10f
            val y = b.height() * 0.10f
            if (x <= 0f || y <= 0f) return
            fun band(l: Float,t: Float,r: Float,bot: Float,x0: Float,y0: Float,x1: Float,y1: Float) {
                paint.shader = android.graphics.LinearGradient(x0,y0,x1,y1,shade,shade and 0x00FFFFFF,android.graphics.Shader.TileMode.CLAMP)
                canvas.drawRect(l,t,r,bot,paint)
            }
            val l=b.left.toFloat(); val t=b.top.toFloat(); val r=b.right.toFloat(); val bot=b.bottom.toFloat()
            band(l,t,l+x,bot,l,t,l+x,t)
            band(r-x,t,r,bot,r,t,r-x,t)
            band(l,t,r,t+y,l,t,l,t+y)
            band(l,bot-y,r,bot,l,bot,l,bot-y)
            paint.shader = null
        }
        override fun setAlpha(alpha: Int) { paint.alpha=alpha; invalidateSelf() }
        override fun setColorFilter(filter: android.graphics.ColorFilter?) { paint.colorFilter=filter; invalidateSelf() }
        @Deprecated("Deprecated in Android") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private fun focusColor(): Int = androidx.core.content.ContextCompat.getColor(root.context,R.color.vision_card_focused)

    private fun makeFrame(): FrameLayout {
        val color = focusColor()
        val outer = FrameLayout(root.context).apply {
            id = View.generateViewId()
            isFocusable = false
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val outerInset = if (featured) dp(6) else dp(3)
            setPadding(outerInset,outerInset,outerInset,outerInset)
            background = GradientDrawable().apply {
                setColor(if (featured) Color.TRANSPARENT else Color.BLACK)
                cornerRadius = if (featured) 0f else dp(12).toFloat()
                if (!featured) setStroke(dp(3),color)
            }
            clipChildren = false
            clipToPadding = false
            elevation = dp(8).toFloat()
        }
        // Inner trim is OUTSIDE the YouTube viewport. The player itself is not masked,
        // clipped or covered; its official branding and UI remain intact.
        val inset = if(featured) 0 else dp(3)
        val inner = FrameLayout(root.context).apply {
            setPadding(inset,inset,inset,inset)
            isFocusable = false
            isClickable = false
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = if(featured) 0f else dp(9).toFloat()
                if(!featured) setStroke(dp(2),color)
            }
        }
        outer.addView(inner,FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
        frameContent = inner
        return outer
    }

    private fun showPosterDuringExpansion() {
        if (featured) return // Keep faded artwork visible until the official player appears.
        val content = frameContent ?: return
        placeholder = ImageView(root.context).apply {
            val art = poster.drawable
            setImageDrawable(art?.constantState?.newDrawable()?.mutate() ?: art)
            scaleType = ImageView.ScaleType.FIT_CENTER
            isFocusable = false
            roundPoster(this)
            content.addView(this,FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun attachCardFrame(): FrameLayout {
        return frame ?: makeFrame().also { f ->
            frame = f
            showPosterDuringExpansion()
            root.addView(f,ConstraintLayout.LayoutParams(0,if(featured) maxOf(poster.height,dp(206)) else root.height).apply {
                startToStart = if (featured) poster.id else ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = if (featured) poster.id else ConstraintLayout.LayoutParams.PARENT_ID
                topToTop = if (featured) poster.id else ConstraintLayout.LayoutParams.PARENT_ID
            })
            if (!featured) hideDetails()
        }
    }

    private fun hideDetails() {
        if (!backgroundSaved) {
            savedBackground = root.background
            savedForeground = root.foreground
            backgroundSaved = true
            root.background = null
            root.foreground = null
        }
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child === poster || child === frame) continue
            hidden.add(child to child.visibility)
            child.visibility = View.INVISIBLE
        }
    }

    private fun beginGridPreview(row: RecyclerView, gap: Int, token: Int, id: String) {
        val available = row.width - row.paddingLeft - row.paddingRight
        val width = TrailerPreviewPolicy.expandedWidth(root.width,gap)
        val height = root.height
        if (width > available || height < dp(206)) { stop(false); return }
        val endX = TrailerPreviewPolicy.previewLeft(root.left,root.width,gap,row.paddingLeft,row.width-row.paddingRight)
        val y = root.top
        if (y < 0 || y + height > row.height) { stop(false); return }
        val startX = root.left
        val startWidth = root.width
        val layer = makeFrame()
        frame = layer
        showPosterDuringExpansion()
        overlayRow = row
        row.addOnScrollListener(overlayScroll)
        row.overlay.add(layer)
        fun place(x: Int,w: Int) {
            layer.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            layer.layout(x,y,x+w,y+height)
        }
        // Replace the selected poster only; slide its neighbours away from the growing frame.
        oldClipChildren = row.clipChildren
        oldClipPadding = row.clipToPadding
        row.clipChildren = true
        row.clipToPadding = true
        faded.add(root to root.alpha)
        root.alpha = 0f
        for (i in 0 until row.childCount) {
            val child = row.getChildAt(i)
            if (child === root || kotlin.math.abs(child.top-root.top) > dp(8)) continue
            val offset = TrailerPreviewPolicy.siblingOffset(child.left, startX, startWidth, endX,width)
            if (offset != 0) moved.add(Triple(child,child.translationX,offset.toFloat()))
        }
        place(startX,startWidth)
        animator = ValueAnimator.ofFloat(0f,1f).apply {
            duration = 380
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                if (eligible(token) && frame === layer) {
                    val f = it.animatedValue as Float
                    place((startX+(endX-startX)*f).toInt(),(startWidth+(width-startWidth)*f).toInt())
                    moved.forEach { (child,original,offset) -> child.translationX = original + offset*f }
                }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!cancelled && eligible(token)) startPlayer(id,token) else if (!cancelled) stop(false)
                }
            })
            start()
        }
    }

    private fun startPlayer(id: String, token: Int) {
        if (!eligible(token) || !visibleEnough(root)) { stop(true); return }
        val origin = "https://${root.context.packageName}"
        val audio = prefs.getBoolean(TrailerPreviewPolicy.AUDIO,true)
        val wide = prefs.getBoolean(TrailerPreviewPolicy.WIDE,false)
        val captions = prefs.getBoolean(TrailerPreviewPolicy.CAPTIONS,false)
        val view = WebView(root.context).apply {
            this.id = View.generateViewId()
            setBackgroundColor(Color.BLACK)
            isFocusable = false
            isFocusableInTouchMode = false
            elevation = 0f
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean =
                    request.isForMainFrame
            }
        }
        val layer = attachCardFrame()
        val content = frameContent ?: return
        placeholder?.let { content.removeView(it) }
        placeholder = null
        player = view
        content.addView(view,FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
        if (overlayRow != null) {
            layer.measure(View.MeasureSpec.makeMeasureSpec(layer.width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(layer.height,View.MeasureSpec.EXACTLY))
            layer.layout(layer.left,layer.top,layer.right,layer.bottom)
        }
        // The official player controls its native aspect ratio; no cropping of controls/branding.
        // Original uses the natural 16:9 player area, expanded uses all available viewport.
        val widthDp = ((frame?.width?.takeIf { it>0 } ?: if (featured) poster.width else root.width)/root.resources.displayMetrics.density).toInt()
        val heightDp = ((if (featured) maxOf(poster.height, dp(206)) - dp(12) else root.height - dp(12)) / root.resources.displayMetrics.density).toInt()
        val originalHeight = (widthDp * 9 / 16).coerceIn(200,heightDp.coerceAtLeast(200))
        val sizing = if (wide) "width:100%;height:100%;" else
            "width:100%;height:100%;max-height:${originalHeight}px;position:absolute;top:50%;transform:translateY(-50%);"
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <style>html,body{background:#000;margin:0;width:100%;height:100%;overflow:hidden}#p{$sizing}</style></head>
            <body><div id="p"></div><script src="https://www.youtube.com/iframe_api"></script><script>
            window.visionState=-1;
            var p;
            function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',videoId:'$id',
            playerVars:{autoplay:0,controls:0,playsinline:1,rel:0,hl:'it',cc_lang_pref:'it',cc_load_policy:${if(captions) 1 else 0},origin:'$origin'},
            events:{onReady:function(e){e.target.${if(audio) "unMute" else "mute"}();e.target.playVideo();},
            onStateChange:function(e){window.visionState=e.data;},onError:function(){window.visionState=-99;}}});}
            </script></body></html>
        """.trimIndent()
        view.doOnLayout {
            if (!eligible(token) || !visibleEnough(view) || player !== view) { stop(false); return@doOnLayout }
            view.loadDataWithBaseURL(origin,html,"text/html","UTF-8",null)
            owner?.lifecycleScope?.launch {
                var elapsed = 0
                var started = false
                while (eligible(token) && player === view && visibleEnough(view)) {
                    delay(800)
                    if (!eligible(token) || player !== view) break
                    view.evaluateJavascript("window.visionState") { result ->
                        if (!eligible(token) || player !== view) return@evaluateJavascript
                        if (result == "1") started = true
                        if (result == "0" || result == "-99" || (!started && elapsed > 20000)) {
                            val row = root.parent as? RecyclerView
                            val next = row?.getChildAdapterPosition(root)?.plus(1)
                            val advance = !featured && result == "0" && prefs.getBoolean(TrailerPreviewPolicy.NEXT,false)
                            stop(true)
                            if (advance && row != null && next != null && next in 0 until (row.adapter?.itemCount ?: 0)) {
                                if (row is BaseGridView) row.setSelectedPosition(next) else row.scrollToPosition(next)
                                row.post { row.findViewHolderForAdapterPosition(next)?.itemView?.requestFocus() }
                            }
                        }
                    }
                    elapsed += 800
                }
                if (player === view) stop(false)
            }
        }
    }

    fun stop(animate: Boolean) {
        val token = ++generation
        job?.cancel(); job = null
        animator?.cancel(); animator = null
        player?.let {
            player = null
            it.onPause()
            it.stopLoading()
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        placeholder = null
        frameContent = null
        frame?.let { f ->
            overlayRow?.overlay?.remove(f) ?: root.removeView(f)
            frame = null
        }
        overlayRow?.let { row ->
            row.removeOnScrollListener(overlayScroll)
            oldClipChildren?.let { row.clipChildren = it }
            oldClipPadding?.let { row.clipToPadding = it }
        }
        overlayRow = null
        oldClipChildren = null; oldClipPadding = null
        moved.forEach { (v,value,_) -> v.translationX = value }
        moved.clear()
        faded.forEach { (v,value) -> v.alpha = value }
        faded.clear()
        hidden.forEach { (v,value) -> v.visibility = value }
        hidden.clear()
        if (backgroundSaved) {
            root.background = savedBackground
            root.foreground = savedForeground
            savedBackground = null; savedForeground = null; backgroundSaved = false
        }
        oldScrollStrategy?.let { horizontalRow?.focusScrollStrategy = it }
        horizontalRow = null; oldScrollStrategy = null
        if (active?.get() === this) active = null
        if (normalWidth > 0) {
            val original = initialWidth
            val reset = {
                root.layoutParams = root.layoutParams.apply { width = original }
                normalWidth = 0
            }
            if (animate && root.isAttachedToWindow) widthTo(normalWidth,token,reset)
            else reset()
        }
    }
    override fun onPause(owner: LifecycleOwner) { stop(false) }
    override fun onViewAttachedToWindow(v: View) { if (root.hasFocus()) onFocus(true) }
    override fun onViewDetachedFromWindow(v: View) {
        stop(false)
        owner?.lifecycle?.removeObserver(this); owner = null
    }
}

package com.streamflixreborn.streamflix.utils

import android.animation.ValueAnimator
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import com.streamflixreborn.streamflix.trailers.NativeTrailer
import com.streamflixreborn.streamflix.trailers.NativeTrailerSafety
import com.streamflixreborn.streamflix.trailers.NativeTrailerSelection
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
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
    private val featuredBackdrop: ImageView? = null,
    // The production default is unchanged. Android tests inject only a local media fixture.
    private val nativeResolver: (String) -> NativeTrailerSelection.Media? = NativeTrailer::resolve,
) : View.OnAttachStateChangeListener, DefaultLifecycleObserver {
    companion object {
        private var active: WeakReference<FocusTrailerPreview>? = null
        private var pending: WeakReference<FocusTrailerPreview>? = null
        /** Close the old preview before replacing the TV search result wall. */
        fun stopActive() {
            pending?.get()?.stop(false)
            active?.get()?.stop(false)
        }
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
    private var nativePlayer: ExoPlayer? = null
    private var nativeMedia: NativeTrailerSelection.Media? = null
    private var nativePage: String? = null
    private var nativeTexture: android.view.TextureView? = null
    private var nativeListener: Player.Listener? = null
    private var nativeStartup: Job? = null
    private var nativeSurfaceWait: Job? = null
    private var nativeProgress: Job? = null
    private var focusStartedMs = 0L
    private var nativeHasRenderedFrame = false
    private var nativeRejectedAudioOnlyMuted = false
    private var nativeProviderBlocked = false
    private val nativeAttempted = mutableSetOf<String>()
    private var nativeCandidates = emptyList<String>()
    private var nativePreparation: Deferred<Pair<String,NativeTrailerSelection.Media>?>? = null
    private var nativeWait: Job? = null
    private var stopping = false
    private var frame: FrameLayout? = null
    private var frameContent: FrameLayout? = null
    private var placeholder: ImageView? = null
    private var overlayRow: RecyclerView? = null
    private var attachedGridHost: ConstraintLayout? = null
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
            if ((dx != 0 || dy != 0) && overlayRow === recyclerView) {
                android.util.Log.d("VisionNativePreview", "row_scroll_cancel dx=$dx dy=$dy")
                stop(false)
            }
        }
    }
    private var animator: ValueAnimator? = null
    private var key: String? = null
    private var lookup: (suspend () -> List<String>)? = null
    private var fallbackVideoId: String? = null
    private var featuredCompleted = false
    private var originalBackdrop: android.graphics.drawable.Drawable? = null
    private var backdropBlurred = false
    private val pendingVideos = java.util.ArrayDeque<String>()
    private var normalWidth = 0
    private var initialWidth = ViewGroup.LayoutParams.WRAP_CONTENT
    private var generation = 0
    private var enabledOnHome = false

    init {
        root.addOnAttachStateChangeListener(this)
        if (!featured) roundPoster(poster,topOnly = true)
    }

    fun bind(identity: String, onHome: Boolean, findTrailer: suspend () -> String?) =
        bindCandidates(identity, onHome, resizePoster = onHome, fallback = null) { listOfNotNull(findTrailer()) }

    fun bindCandidates(identity: String, enabled: Boolean, resizePoster: Boolean = false,
                       fallback: String? = null, findTrailers: suspend () -> List<String>) {
        val changed = key != identity || enabledOnHome != enabled
        if (changed) {
            stop(false)
            featuredCompleted = false
        }
        key = identity
        enabledOnHome = enabled
        lookup = findTrailers
        fallbackVideoId = fallback
        if (enabled && resizePoster && !fixedGrid && !featured) {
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
        if (!focused) {
            if (job?.isActive == true || frame != null) android.util.Log.d("VisionNativePreview", "active_focus_lost window=" + root.hasWindowFocus() + " shown=" + root.isShown)
            stop(true); return
        }
        if (!enabledOnHome || !prefs.getBoolean(TrailerPreviewPolicy.ENABLED,true) ||
            (featured && featuredCompleted)) return
        if (job?.isActive == true || player != null || frame != null) return
        // A cancelled restore animation cannot be the width basis for a new preview.
        if (normalWidth > 0) stop(false)
        val lifecycleOwner = root.findViewTreeLifecycleOwner() ?: return
        owner?.lifecycle?.removeObserver(this)
        owner = lifecycleOwner
        lifecycleOwner.lifecycle.addObserver(this)
        pending?.get()?.takeIf { it !== this }?.stop(false)
        pending = WeakReference(this)
        nativePreparation?.cancel(); nativePreparation = null
        nativeWait?.cancel(); nativeWait = null
        nativeMedia = null
        nativePage = null
        nativeAttempted.clear()
        nativeCandidates = emptyList()
        nativeProviderBlocked = false
        nativeRejectedAudioOnlyMuted = false
        val token = ++generation
        focusStartedMs = android.os.SystemClock.elapsedRealtime()
        job = lifecycleOwner.lifecycleScope.launch {
            val focusDelay = TrailerPreviewPolicy.delayMillis(prefs.getInt(TrailerPreviewPolicy.DELAY,3000)).toLong()
            val nativeSelected = prefs.getBoolean("VISION_NATIVE_TRAILER",false)
            val finder = lookup ?: return@launch
            val fallback = fallbackVideoId
            suspend fun findCandidates(): List<String> {
                val found = NativeTrailerSafety.recover({ logNativeFailure("lookup", it) }) {
                    withTimeoutOrNull(12000) { withContext(Dispatchers.IO) { finder() } }
                }
                return TrailerPreviewPolicy.trailerCandidates(found.orEmpty(), fallback)
            }
            val candidates: List<String>
            if (nativeSelected) {
                TvCrashDiagnostics.stage("trailer_native_prepare")
                // Debounce focus movement, then overlap extraction with the existing
                // user-selected focus delay. Do not start playback until that delay ends.
                val started = android.os.SystemClock.elapsedRealtime()
                val debounce = minOf(focusDelay, 180L)
                delay(debounce)
                if (!eligible(token)) return@launch
                candidates = findCandidates()
                android.util.Log.i("VisionNativePreview", "metadata_elapsed_ms=" + (android.os.SystemClock.elapsedRealtime() - focusStartedMs) + " count=" + candidates.size)
                if (!eligible(token)) {
                    android.util.Log.d("VisionNativePreview", "focus_lost_after_metadata")
                    return@launch
                }
                if (candidates.isEmpty()) {
                    TvCrashDiagnostics.stage("trailer_native_no_candidates")
                    return@launch
                }
                // A valid trailer identity, not a fully extracted media URL, unlocks
                // the existing preview layout. Keep extraction cancellable and bounded.
                nativeCandidates = candidates
                nativePreparation = async { prepareNativeCandidate() }
                delay((focusDelay - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(0L))
                if (!eligible(token) || !prefs.getBoolean("VISION_NATIVE_TRAILER",false)) {
                    android.util.Log.d("VisionNativePreview", "focus_delay_rejected hasFocus=" + root.hasFocus() + " window=" + root.hasWindowFocus() + " attached=" + root.isAttachedToWindow + " lifecycle=" + owner?.lifecycle?.currentState)
                    nativePreparation?.cancel()
                    return@launch
                }
            } else {
                val started = android.os.SystemClock.elapsedRealtime()
                delay(minOf(focusDelay, 180L))
                if (!eligible(token)) return@launch
                candidates = findCandidates()
                delay((focusDelay - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(0L))
                if (prefs.getBoolean("VISION_NATIVE_TRAILER",false)) return@launch
            }
            if (!eligible(token)) return@launch
            val id = candidates.firstOrNull() ?: return@launch
            pendingVideos.clear()
            pendingVideos.addAll(candidates.drop(1))
            val row = root.parent as? RecyclerView ?: return@launch
            val density = root.resources.displayMetrics.density
            if (root.height < (TrailerPreviewPolicy.posterHeight(0) * density).toInt() || root.width <= 0) return@launch
            active?.get()?.takeIf { it !== this@FocusTrailerPreview }?.stop(false)
            active = WeakReference(this@FocusTrailerPreview)
            if (pending?.get() === this@FocusTrailerPreview) pending = null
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
                    if (eligible(token)) {
                        root.layoutParams = root.layoutParams.apply { this.width = width }
                        root.requestLayout()
                        root.doOnLayout {
                            if (eligible(token) && TrailerPreviewPolicy.expansionReady(root.width,width)) startPlayer(id,token)
                            else if (generation == token) stop(false)
                        }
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

    internal class FeaturedArtworkFade : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val shade = Color.rgb(20,28,37)
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            val x = b.width() * maxOf(TrailerPreviewPolicy.FEATURED_FADE_FRACTION, 0.68f)
            if (x <= 0f || b.height() <= 0) return
            fun band(l: Float,t: Float,r: Float,bot: Float,x0: Float,y0: Float,x1: Float,y1: Float) {
                paint.shader = android.graphics.LinearGradient(x0,y0,x1,y1,shade,shade and 0x00FFFFFF,android.graphics.Shader.TileMode.CLAMP)
                canvas.drawRect(l,t,r,bot,paint)
            }
            val l=b.left.toFloat(); val t=b.top.toFloat(); val r=b.right.toFloat(); val bot=b.bottom.toFloat()
            // Both axes end in the exact Home catalog background (#141C25).
            // Transparencies compound smoothly at the lower-left corner instead
            // of producing separate opaque rectangles or contrasting trim.
            val y = b.height() * 0.42f
            band(l,t,r,bot,l,t,l+x,t)
            band(l,t,r,bot,l,bot,l,bot-y)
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
            val outerInset = if (featured) 0 else dp(3)
            setPadding(outerInset,outerInset,outerInset,outerInset)
            background = GradientDrawable().apply {
                setColor(if (featured) Color.TRANSPARENT else Color.BLACK)
                cornerRadius = if (featured) 0f else dp(12).toFloat()
                if (!featured) setStroke(dp(3),color)
            }
            clipChildren = false
            clipToPadding = false
            elevation = if (featured && prefs.getBoolean("VISION_NATIVE_TRAILER",false)) 0f else dp(8).toFloat()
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
        if (featured && !prefs.getBoolean("VISION_NATIVE_TRAILER",false)) return // Official player remains uncovered.
        val content = frameContent ?: return
        placeholder = ImageView(root.context).apply {
            val art = poster.drawable
            setImageDrawable(art?.constantState?.newDrawable()?.mutate() ?: art)
            scaleType = if (featured) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
            isFocusable = false
            if (!featured) roundPoster(this)
            content.addView(this,FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun attachCardFrame(): FrameLayout {
        return frame ?: makeFrame().also { f ->
            frame = f
            showPosterDuringExpansion()
            root.addView(f,ConstraintLayout.LayoutParams(0,if(featured && prefs.getBoolean("VISION_NATIVE_TRAILER",false)) poster.height else if(featured) TrailerPreviewPolicy.featuredVideoHeight(root.height,poster.height) else root.height).apply {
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
        android.util.Log.d("VisionNativePreview", "grid_begin left=" + root.left + " top=" + root.top + " w=$width available=$available height=$height rowH=" + row.height)
        if (width > available || height < dp(TrailerPreviewPolicy.posterHeight(0))) { android.util.Log.d("VisionNativePreview", "grid_size_rejected"); stop(false); return }
        val endX = TrailerPreviewPolicy.previewLeft(root.left,root.width,gap,row.paddingLeft,row.width-row.paddingRight)
        val y = root.top
        if (y < 0 || y + height > row.height) { android.util.Log.d("VisionNativePreview", "grid_y_rejected"); stop(false); return }
        val startX = root.left
        val startWidth = root.width
        val layer = makeFrame()
        frame = layer
        showPosterDuringExpansion()
        overlayRow = row
        row.addOnScrollListener(overlayScroll)
        // The Home category and search both have a real ConstraintLayout host.
        // A visual-only RecyclerView overlay cannot reliably render a TextureView:
        // the identical local clip rendered in the first position but failed in
        // the middle and last. Mount the frame in the actual view hierarchy.
        val host = row.parent as? ConstraintLayout
        if (host != null && (y < row.paddingTop || y + height > row.height - row.paddingBottom)) {
            android.util.Log.d("VisionNativePreview", "grid_padding_rejected")
            stop(false); return
        }
        attachedGridHost = host
        if (host == null) row.overlay.add(layer)
        fun place(x: Int,w: Int) {
            val left = if (host != null) row.left + x else x
            val top = if (host != null) row.top + y else y
            if (host != null) {
                val layout = (layer.layoutParams as? ConstraintLayout.LayoutParams)
                    ?: ConstraintLayout.LayoutParams(w,height).apply {
                        leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
                        topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                    }
                layout.width = w
                layout.height = height
                layout.leftMargin = left
                layout.topMargin = top
                if (layer.parent == null) host.addView(layer,layout)
            }
            layer.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            layer.layout(left,top,left+w,top+height)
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
                    android.util.Log.d("VisionNativePreview", "grid_anim_end cancelled=$cancelled eligible=" + eligible(token) + " frameW=" + layer.width + " expected=$width")
                    if (!cancelled && eligible(token)) {
                        place(endX,width)
                        moved.forEach { (child,original,offset) -> child.translationX = original + offset }
                        layer.post {
                            if (eligible(token) && frame === layer && TrailerPreviewPolicy.expansionReady(layer.width,width))
                                startPlayer(id,token)
                            else if (generation == token) stop(false)
                        }
                    } else if (!cancelled) stop(false)
                }
            })
            start()
        }
    }

    private fun setFeaturedBackdropBlur(blur: Boolean) {
        if (!featured || backdropBlurred == blur) return
        val backdrop = featuredBackdrop ?: return
        backdropBlurred = blur
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            val effect = if (blur) android.graphics.RenderEffect.createBlurEffect(
                dp(18).toFloat(), dp(18).toFloat(), android.graphics.Shader.TileMode.CLAMP
            ) else null
            // Render effect applies ONLY to the separate static backdrop ImageView.
            backdrop.setRenderEffect(effect)
            return
        }
        // Older TV boxes: a tiny one-off bitmap blur; no per-frame processing or video drawing.
        if (!blur) {
            originalBackdrop?.let { backdrop.setImageDrawable(it) }
            originalBackdrop = null
            return
        }
        val drawable = backdrop.drawable ?: return
        val bitmap = android.graphics.Bitmap.createBitmap(64,36,android.graphics.Bitmap.Config.ARGB_8888)
        val oldBounds = android.graphics.Rect(drawable.bounds)
        try {
            drawable.setBounds(0,0,64,36)
            drawable.draw(android.graphics.Canvas(bitmap))
        } finally { drawable.setBounds(oldBounds) }
        val pixels = IntArray(64*36)
        bitmap.getPixels(pixels,0,64,0,0,64,36)
        val blurred = IntArray(pixels.size)
        for (y in 0 until 36) for (x in 0 until 64) {
            var a=0; var r=0; var g=0; var b=0; var count=0
            for (dy in -2..2) for (dx in -2..2) {
                val pixel = pixels[(y+dy).coerceIn(0,35)*64+(x+dx).coerceIn(0,63)]
                a += Color.alpha(pixel); r += Color.red(pixel); g += Color.green(pixel); b += Color.blue(pixel)
                count++
            }
            blurred[y*64+x] = Color.argb(a/count,r/count,g/count,b/count)
        }
        bitmap.setPixels(blurred,0,64,0,0,64,36)
        originalBackdrop = drawable
        backdrop.setImageDrawable(android.graphics.drawable.BitmapDrawable(backdrop.resources,bitmap).apply {
            setFilterBitmap(true)
        })
    }

    private suspend fun prepareNativeCandidate(): Pair<String,NativeTrailerSelection.Media>? =
        withTimeoutOrNull(12000) {
            NativeTrailerSafety.firstPlayable(nativeCandidates.filterNot { it in nativeAttempted }) { candidate ->
                kotlin.coroutines.coroutineContext.ensureActive()
                if (nativeProviderBlocked) return@firstPlayable null
                nativeAttempted.add(candidate)
                val page = "https://www.youtube.com/watch?v=$candidate"
                NativeTrailerSafety.recover({ error ->
                    nativeProviderBlocked = generateSequence(error) { it.cause }.take(8).any {
                        it.javaClass.simpleName == "SignInConfirmNotBotException"
                    }
                    logNativeFailure("resolve", error)
                }) {
                    runInterruptible(Dispatchers.IO) { nativeResolver(page) }?.let { page to it }
                }
            }
        }

    private fun retryNativeAfterFailure(token: Int) {
        if (!eligible(token) || nativeProviderBlocked || nativeCandidates.none { it !in nativeAttempted } ||
            !prefs.getBoolean("VISION_NATIVE_TRAILER",false)) {
            stop(false); return
        }
        val content = frameContent
        val oldTexture = nativeTexture
        releaseNative()
        oldTexture?.let { content?.removeView(it) }
        nativeMedia = null
        nativePage = null
        nativeHasRenderedFrame = false
        nativePreparation?.cancel()
        nativeWait?.cancel()
        nativeWait = null
        setFeaturedBackdropBlur(false)
        if (placeholder == null) showPosterDuringExpansion()
        val lifecycleOwner = owner ?: return stop(false)
        val nextId = nativeCandidates.first { it !in nativeAttempted }
        nativePreparation = lifecycleOwner.lifecycleScope.async { prepareNativeCandidate() }
        startPlayer(nextId,token)
    }

    private fun startPlayer(id: String, token: Int) {
        val visibleTarget = frame?.takeIf { it.width > 0 && it.height > 0 } ?: root
        if (!eligible(token) || !visibleEnough(visibleTarget)) {
            android.util.Log.d("VisionNativePreview", "start_rejected eligible=" + eligible(token) + " visible=" + visibleEnough(visibleTarget))
            stop(true); return
        }
        val origin = "https://${root.context.packageName}"
        val audio = prefs.getBoolean(TrailerPreviewPolicy.AUDIO,true)
        val wide = prefs.getBoolean(TrailerPreviewPolicy.WIDE,false)
        val captions = prefs.getBoolean(TrailerPreviewPolicy.CAPTIONS,false)
        val preparation = nativePreparation
        if (preparation != null && nativeMedia == null) {
            android.util.Log.d("VisionNativePreview", "player_waiting_for_local_or_authorized_media")
            // The official WebView must never be selected just because native
            // extraction is still pending or failed. The poster frame remains
            // expanded with artwork; the featured image stays until playback.
            TvCrashDiagnostics.stage("trailer_native_wait")
            if (nativeWait?.isActive == true) return
            val lifecycleOwner = owner ?: return stop(false)
            nativeWait = lifecycleOwner.lifecycleScope.launch {
                val result = preparation.await()
                if (!eligible(token) || !prefs.getBoolean("VISION_NATIVE_TRAILER",false)) {
                    if (generation == token) stop(false)
                    return@launch
                }
                if (result == null) {
                    TvCrashDiagnostics.stage("trailer_native_no_playable_stream")
                    android.util.Log.w("VisionNativePreview", "Native preparation returned no playable stream")
                    nativeWait = null
                    retryNativeAfterFailure(token)
                    return@launch
                }
                nativePage = result.first
                nativeMedia = result.second
                nativeWait = null
                startPlayer(id,token)
            }
            return
        }
        if (nativeMedia != null) {
            TvCrashDiagnostics.stage("trailer_native_start")
            android.util.Log.d("VisionNativePreview", "player_starting")
            val media = nativeMedia ?: return stop(false)
            val started = android.os.SystemClock.elapsedRealtime()
            val ok = NativeTrailerSafety.recover({ logNativeFailure("start", it) }) {
                attachCardFrame()
                val content = frameContent ?: return stop(false)
                if (featured) content.foreground = FeaturedArtworkFade()
                val video = android.view.TextureView(root.context).apply {
                    isFocusable = false
                    isClickable = false
                }
                nativeTexture = video
                content.addView(video, FrameLayout.LayoutParams(-1,-1))
                placeholder?.bringToFront()
                val exo = ExoPlayer.Builder(root.context).build()
                nativePlayer = exo
                // Use the same Android media-audio route and focus handling as the TV movie player.
                exo.setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                exo.setVideoTextureView(video)
                fun applyNativeCrop() {
                    if (nativePlayer !== exo || generation != token) return
                    val size = exo.videoSize
                    if (size.width <= 0 || size.height <= 0 || video.width <= 0 || video.height <= 0) return
                    val sourceAspect = size.width.toFloat() * size.pixelWidthHeightRatio / size.height
                    val viewportAspect = video.width.toFloat() / video.height
                    if (!sourceAspect.isFinite() || sourceAspect <= 0f || viewportAspect <= 0f) return
                    val fill = sourceAspect / viewportAspect
                    // Expanded format deliberately applies a modest central crop, not stretch.
                    // The hero always fills its larger backdrop. Encoded bars can vary by clip.
                    val overscan = if (wide || featured) 1.12f else 1.03f
                    val scaleX = maxOf(1f, fill)*overscan
                    val scaleY = maxOf(1f, 1f/fill)*overscan
                    video.setTransform(android.graphics.Matrix().apply {
                        setScale(scaleX,scaleY,video.width/2f,video.height/2f)
                    })
                }
                video.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyNativeCrop() }
                nativeHasRenderedFrame = false
                exo.volume = 0f
                fun syncNativeAudio() {
                    if (nativePlayer !== exo || generation != token) return
                    val selectedAudio = exo.currentTracks.groups.any { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO && it.isSelected }
                    val desired = TrailerPreviewPolicy.nativeAudioVolume(
                        prefs.getBoolean(TrailerPreviewPolicy.AUDIO, true), nativeHasRenderedFrame, selectedAudio)
                    if (exo.volume != desired) {
                        exo.volume = desired
                        android.util.Log.d("VisionNativePreview", "native_audio volume=$desired selected=$selectedAudio rendered=$nativeHasRenderedFrame")
                    }
                }
                val listener = object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) { applyNativeCrop() }
                    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                        if (nativePlayer !== exo || generation != token) return
                        if (nativeHasRenderedFrame) { syncNativeAudio(); return }
                        val audioTrack = tracks.groups.any { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO && it.isSelected }
                        val videoTrack = tracks.groups.any { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO && it.isSelected }
                        // A known audio-only source cannot ever render a video frame.
                        // Refuse it immediately, silently, rather than waiting up to 10s.
                        if (audioTrack && !videoTrack) {
                            nativeRejectedAudioOnlyMuted = exo.volume == 0f
                            exo.volume = 0f
                            android.util.Log.w("VisionNativePreview", "audio_only_rejected_before_render muted=$nativeRejectedAudioOnlyMuted")
                            finishNative(token, exo, failed = true)
                        }
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        logNativeFailure("playback", error)
                        finishNative(token, exo, failed = true)
                    }
                    override fun onPlaybackStateChanged(state: Int) {
                        if (nativePlayer !== exo) return
                        syncNativeAudio()
                        android.util.Log.d("VisionNativePreview", "native_state=$state surface=" + video.isAvailable +
                            " size=" + video.width + "x" + video.height + " rendered=$nativeHasRenderedFrame")
                        if (!eligible(token)) { finishNative(token, exo); return }
                        if (state == Player.STATE_ENDED) {
                            finishNative(token, exo, failed = !nativeHasRenderedFrame, completed = nativeHasRenderedFrame)
                        }
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) { syncNativeAudio() }
                    override fun onRenderedFirstFrame() {
                        root.post {
                            if (generation != token || nativePlayer !== exo) return@post
                            if (!eligible(token)) { stop(false); return@post }
                            nativeStartup?.cancel()
                            nativeStartup = null
                            val rendered = NativeTrailerSafety.recover({ logNativeFailure("first_frame", it) }) {
                                applyNativeCrop()
                                placeholder?.let { content.removeView(it) }
                                placeholder = null
                                nativeHasRenderedFrame = true
                                syncNativeAudio()
                                setFeaturedBackdropBlur(true)
                                val now = android.os.SystemClock.elapsedRealtime()
                                android.util.Log.i("VisionNativePreview", "first_frame_ms=" +
                                    (now - started) + " focus_to_frame_ms=" + (now - focusStartedMs))
                                if (nativeProgress?.isActive != true) watchNativeProgress(token, exo)
                                true
                            }
                            if (rendered != true) finishNative(token, exo, failed = true)
                        }
                    }
                }
                nativeListener = listener
                exo.addListener(listener)
                val audioUrl = media.audioUrl
                if (audioUrl == null) {
                    exo.setMediaItem(MediaItem.fromUri(media.videoUrl))
                } else {
                    val factory = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(root.context))
                    val videoSource = factory.createMediaSource(MediaItem.fromUri(media.videoUrl))
                    val audioSource = factory.createMediaSource(MediaItem.fromUri(audioUrl))
                    exo.setMediaSource(MergingMediaSource(true, true, videoSource, audioSource))
                }
                // A TextureView added to a moving/expanding card may not have a
                // real surface yet. Start the existing media only after its surface
                // and layout are ready; never play audio against a missing video view.
                val lifecycleOwner = owner ?: return stop(false)
                nativeSurfaceWait = lifecycleOwner.lifecycleScope.launch {
                    val surfaceReady = withTimeoutOrNull(4000L) {
                        while (generation == token && nativePlayer === exo && eligible(token) &&
                            (!video.isAvailable || video.width <= 0 || video.height <= 0)) delay(16L)
                        generation == token && nativePlayer === exo && eligible(token) &&
                            video.isAvailable && video.width > 0 && video.height > 0
                    } == true
                    if (generation != token || nativePlayer !== exo) return@launch
                    if (!surfaceReady) {
                        android.util.Log.w("VisionNativePreview", "surface_not_ready_restore_artwork")
                        finishNative(token, exo)
                        return@launch
                    }
                    android.util.Log.d("VisionNativePreview", "surface_ready size=" + video.width + "x" + video.height)
                    // Startup budget starts only when a real video surface is ready.
                    nativeStartup = lifecycleOwner.lifecycleScope.launch {
                        delay(10000L)
                        if (generation == token && nativePlayer === exo && !nativeHasRenderedFrame)
                            finishNative(token, exo, failed = true)
                    }
                    val prepared = NativeTrailerSafety.recover({ logNativeFailure("prepare", it) }) {
                        exo.prepare()
                        exo.play()
                        true
                    }
                    if (prepared != true) finishNative(token, exo, failed = true)
                }
                true
            }
            if (ok != true) {
                nativePage?.let(NativeTrailer::invalidate)
                retryNativeAfterFailure(token)
            }
            return
        }
        if (prefs.getBoolean("VISION_NATIVE_TRAILER",false)) {
            // Do not silently change the selected native route or work around an access denial.
            TvCrashDiagnostics.stage("trailer_native_no_playable_stream")
            stop(false); return
        }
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
        val heightDp = ((if (featured) TrailerPreviewPolicy.featuredVideoHeight(root.height,poster.height) else root.height - dp(12)) / root.resources.displayMetrics.density).toInt()
        val originalHeight = (widthDp * 9 / 16).coerceIn(200,heightDp.coerceAtLeast(200))
        // The featured anchor is constrained to native 16:9; fill it without crop or overlay.
        val sizing = if (featured || wide) "width:100%;height:100%;" else
            "width:100%;height:100%;max-height:${originalHeight}px;position:absolute;top:50%;transform:translateY(-50%);"
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <style>html,body{background:#000;margin:0;width:100%;height:100%;overflow:hidden}#p{$sizing}</style></head>
            <body><div id="p"></div><script src="https://www.youtube.com/iframe_api"></script><script>
            window.visionState=-1;
            var p;
            function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',videoId:'$id',
            playerVars:{autoplay:0,controls:0,playsinline:1,rel:0,hl:'it',cc_lang_pref:'it',cc_load_policy:${if(captions) 1 else 0},origin:'$origin'},
            events:{onReady:function(e){${TrailerPreviewPolicy.officialAudioCommand(audio)}e.target.playVideo();},
            onStateChange:function(e){window.visionState=e.data;if(e.data===1){${TrailerPreviewPolicy.officialAudioCommand(audio)}}},onError:function(){window.visionState=-99;}}});}
            </script></body></html>
        """.trimIndent()
        view.doOnLayout {
            if (!eligible(token) || !visibleEnough(view) || player !== view) { stop(false); return@doOnLayout }
            setFeaturedBackdropBlur(true)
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
                        val failed = result == "-99" || (!started && elapsed > 20000)
                        if (failed && pendingVideos.isNotEmpty()) {
                            val nextVideo = pendingVideos.removeFirst()
                            player = null
                            view.onPause()
                            (view.parent as? ViewGroup)?.removeView(view)
                            view.destroy()
                            if (eligible(token)) startPlayer(nextVideo, token) else stop(false)
                            return@evaluateJavascript
                        }
                        if (result == "0" || failed) {
                            if (featured) featuredCompleted = true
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

    private fun logNativeFailure(stage: String, error: Throwable) {
        android.util.Log.w("VisionNativePreview", "$stage: ${error.javaClass.simpleName}")
        TvCrashDiagnostics.stage("trailer_$stage:${error.javaClass.simpleName}")
    }

    private fun finishNative(token: Int, exo: ExoPlayer, failed: Boolean = false, completed: Boolean = false) {
        // Media3 may call back synchronously while changing state. Release only
        // after that callback returns, and never close a newer preview.
        root.post {
            if (generation != token || nativePlayer !== exo) return@post
            if (failed) {
                nativePage?.let(NativeTrailer::invalidate)
                retryNativeAfterFailure(token)
            } else {
                if (completed && featured) featuredCompleted = true
                stop(completed)
            }
        }
    }

    /** Monitor only this active player after a rendered frame. Avoid any new source
     * request: one bounded recovery on the same media, then restore artwork. */
    private fun watchNativeProgress(token: Int, exo: ExoPlayer) {
        nativeProgress?.cancel()
        nativeProgress = owner?.lifecycleScope?.launch {
            var lastPosition = exo.currentPosition
            var lastAdvance = android.os.SystemClock.elapsedRealtime()
            var recoveryAttempted = false
            var bufferStarted = 0L
            var lastBuffered = exo.bufferedPosition
            while (generation == token && nativePlayer === exo) {
                delay(500L)
                if (generation != token || nativePlayer !== exo) break
                if (!eligible(token)) { finishNative(token, exo); break }
                val state = exo.playbackState
                if (state == Player.STATE_ENDED) break
                val now = android.os.SystemClock.elapsedRealtime()
                val position = exo.currentPosition
                if (state == Player.STATE_BUFFERING && exo.playWhenReady) {
                    if (bufferStarted == 0L) {
                        bufferStarted = now
                        android.util.Log.d("VisionNativePreview", "rebuffer_started buffered_ms=" + exo.totalBufferedDuration)
                    }
                    val buffered = exo.bufferedPosition
                    if (buffered > lastBuffered + 100L) lastAdvance = now
                    lastBuffered = buffered
                    // A healthy rebuffer needs data, not a seek that discards it.
                    // Give loading a bounded chance, then restore the poster rather
                    // than loop indefinitely or fetch a different source.
                    if (now - lastAdvance >= 12000L || now - bufferStarted >= 30000L) {
                        android.util.Log.w("VisionNativePreview", "rebuffer_timeout_restore_artwork")
                        finishNative(token, exo)
                        break
                    }
                    continue
                }
                if (bufferStarted != 0L) {
                    android.util.Log.i("VisionNativePreview", "rebuffer_elapsed_ms=" + (now - bufferStarted))
                    bufferStarted = 0L
                    lastAdvance = now
                }
                lastBuffered = exo.bufferedPosition
                if (!exo.playWhenReady || kotlin.math.abs(position - lastPosition) >= 100L) {
                    lastPosition = position
                    lastAdvance = now
                    continue
                }
                // The controlled idle interruption is recoverable immediately;
                // do not display a frozen image for eight seconds first.
                val stallLimit = if (state == Player.STATE_IDLE) 1800L else 4000L
                if (now - lastAdvance < stallLimit) continue
                if (!recoveryAttempted) {
                    recoveryAttempted = true
                    android.util.Log.w("VisionNativePreview", "post_frame_stall_detected state=$state; bounded same-media recovery")
                    val recovered = NativeTrailerSafety.recover({ logNativeFailure("stall_recovery", it) }) {
                        if (state == Player.STATE_IDLE) exo.prepare()
                        else if (exo.isCurrentMediaItemSeekable) exo.seekTo(position)
                        exo.play()
                        true
                    }
                    if (recovered != true) { finishNative(token, exo); break }
                    lastAdvance = now
                } else {
                    android.util.Log.w("VisionNativePreview", "post_frame_stall_restore_artwork")
                    finishNative(token, exo)
                    break
                }
            }
        }
    }

    private fun releaseNative() {
        nativeSurfaceWait?.cancel()
        nativeSurfaceWait = null
        nativeProgress?.cancel()
        nativeProgress = null
        nativeStartup?.cancel()
        nativeStartup = null
        val exo = nativePlayer
        val listener = nativeListener
        val texture = nativeTexture
        nativePlayer = null
        nativeListener = null
        nativeTexture = null
        if (exo != null) {
            NativeTrailerSafety.recover({ logNativeFailure("remove_listener", it) }) {
                listener?.let { exo.removeListener(it) }
            }
            NativeTrailerSafety.recover({ logNativeFailure("detach_surface", it) }) {
                texture?.let { exo.clearVideoTextureView(it) }
            }
            NativeTrailerSafety.recover({ logNativeFailure("release", it) }) { exo.release() }
        }
    }

    fun stop(animate: Boolean) {
        if (stopping) return
        stopping = true
        try {
        if (nativePlayer != null || frame != null) android.util.Log.d("VisionNativePreview", "preview_stop rendered=$nativeHasRenderedFrame focus=" + root.hasFocus() + " window=" + root.hasWindowFocus() + " lifecycle=" + owner?.lifecycle?.currentState)
        val token = ++generation
        job?.cancel(); job = null
        nativePreparation?.cancel(); nativePreparation = null
        nativeWait?.cancel(); nativeWait = null
        nativeMedia = null
        nativePage = null
        nativeHasRenderedFrame = false
        nativeProviderBlocked = false
        nativeAttempted.clear()
        nativeCandidates = emptyList()
        releaseNative()
        animator?.cancel(); animator = null
        NativeTrailerSafety.recover({ logNativeFailure("restore_backdrop", it) }) {
            setFeaturedBackdropBlur(false)
        }
        player?.let {
            player = null
            it.onPause()
            it.stopLoading()
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        placeholder = null
        pendingVideos.clear()
        frameContent = null
        frame?.let { f ->
            val host = attachedGridHost
            if (host != null) host.removeView(f)
            else overlayRow?.overlay?.remove(f) ?: root.removeView(f)
            frame = null
        }
        attachedGridHost = null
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
        if (pending?.get() === this) pending = null
        if (normalWidth > 0) {
            val original = initialWidth
            val reset = {
                root.layoutParams = root.layoutParams.apply { width = original }
                normalWidth = 0
            }
            if (animate && root.isAttachedToWindow) widthTo(normalWidth,token,reset)
            else reset()
        }
        } finally {
            stopping = false
        }
    }
    override fun onPause(owner: LifecycleOwner) {
        if (nativePlayer != null || frame != null) android.util.Log.d("VisionNativePreview", "preview_lifecycle_pause")
        stop(false)
    }
    override fun onViewAttachedToWindow(v: View) { if (root.hasFocus()) onFocus(true) }
    override fun onViewDetachedFromWindow(v: View) {
        if (nativePlayer != null || frame != null) android.util.Log.d("VisionNativePreview", "preview_view_detached")
        stop(false)
        owner?.lifecycle?.removeObserver(this); owner = null
    }
}

package com.streamflixreborn.streamflix.utils

import android.animation.ValueAnimator
import android.graphics.Color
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
) : View.OnAttachStateChangeListener, DefaultLifecycleObserver {
    companion object {
        private var active: WeakReference<FocusTrailerPreview>? = null
        fun roundPoster(view: ImageView) {
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    outline.setRoundRect(0,0,v.width,v.height,8f*v.resources.displayMetrics.density)
                }
            }
            view.clipToOutline = true
        }
    }

    private val prefs = PreferenceManager.getDefaultSharedPreferences(root.context)
    private var owner: LifecycleOwner? = null
    private var job: Job? = null
    private var player: WebView? = null
    private var animator: ValueAnimator? = null
    private var key: String? = null
    private var lookup: (suspend () -> String?)? = null
    private var normalWidth = 0
    private var initialWidth = ViewGroup.LayoutParams.WRAP_CONTENT
    private var generation = 0
    private var enabledOnHome = false

    init {
        root.addOnAttachStateChangeListener(this)
        roundPoster(poster)
    }

    fun bind(identity: String, onHome: Boolean, findTrailer: suspend () -> String?) {
        val changed = key != identity || enabledOnHome != onHome
        if (changed) stop(false)
        key = identity
        enabledOnHome = onHome
        lookup = findTrailer
        if (onHome) {
            val h = (TrailerPreviewPolicy.posterHeight(prefs.getInt(TrailerPreviewPolicy.POSTER_HEIGHT,220)) *
                root.resources.displayMetrics.density).toInt()
            if (poster.layoutParams.height != h) {
                poster.layoutParams = poster.layoutParams.apply { height = h }
            }
        }
        if (changed && root.hasFocus()) onFocus(true)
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
            val id = try { withTimeoutOrNull(9000) { withContext(Dispatchers.IO) { finder() } } }
                     catch (e: CancellationException) { throw e }
                     catch (_: Exception) { null } ?: return@launch
            if (!eligible(token) || !id.matches(Regex("[A-Za-z0-9_-]{11}"))) return@launch
            val row = root.parent as? HorizontalGridView ?: return@launch
            val density = root.resources.displayMetrics.density
            if (poster.height < (200 * density).toInt() || root.width <= 0) return@launch
            active?.get()?.takeIf { it !== this@FocusTrailerPreview }?.stop(false)
            active = WeakReference(this@FocusTrailerPreview)
            normalWidth = root.width
            initialWidth = root.layoutParams.width
            val gap = row.horizontalSpacing
            widthTo(TrailerPreviewPolicy.expandedWidth(normalWidth,gap),token) {
                if (eligible(token)) root.post {
                    if (eligible(token)) startPlayer(id,token)
                    else stop(false)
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
            duration = 250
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

    private fun startPlayer(id: String, token: Int) {
        if (!eligible(token) || !visibleEnough(root)) { stop(true); return }
        val origin = "https://${root.context.packageName}"
        val audio = prefs.getBoolean(TrailerPreviewPolicy.AUDIO,true)
        val wide = prefs.getBoolean(TrailerPreviewPolicy.WIDE,false)
        val view = WebView(root.context).apply {
            this.id = View.generateViewId()
            setBackgroundColor(Color.BLACK)
            isFocusable = false
            isFocusableInTouchMode = false
            elevation = 4f * resources.displayMetrics.density
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean =
                    request.isForMainFrame
            }
        }
        val params = ConstraintLayout.LayoutParams(0,0).apply {
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            topToTop = poster.id
            bottomToBottom = poster.id
        }
        player = view
        root.addView(view,params)
        // The official player controls its native aspect ratio; no cropping of controls/branding.
        // Original uses the natural 16:9 player area, expanded uses all available viewport.
        val widthDp = (root.width/root.resources.displayMetrics.density).toInt()
        val heightDp = (poster.height/root.resources.displayMetrics.density).toInt()
        val originalHeight = (widthDp * 9 / 16).coerceIn(200,heightDp.coerceAtLeast(200))
        val sizing = if (wide) "width:100%;height:100%;" else
            "width:100%;height:${originalHeight}px;position:absolute;top:50%;transform:translateY(-50%);"
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <style>html,body{background:#000;margin:0;width:100%;height:100%;overflow:hidden}#p{$sizing}</style></head>
            <body><div id="p"></div><script src="https://www.youtube.com/iframe_api"></script><script>
            window.visionState=-1;
            var p;
            function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',videoId:'$id',
            playerVars:{autoplay:0,controls:1,playsinline:1,rel:0,origin:'$origin'},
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
                            val row = root.parent as? HorizontalGridView
                            val next = row?.getChildAdapterPosition(root)?.plus(1)
                            val advance = result == "0" && prefs.getBoolean(TrailerPreviewPolicy.NEXT,false)
                            stop(true)
                            if (advance && row != null && next != null && next in 0 until (row.adapter?.itemCount ?: 0)) {
                                row.setSelectedPosition(next)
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
            root.removeView(it)
            it.destroy()
        }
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

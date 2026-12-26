package com.streamflixreborn.streamflix.utils

import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.Toast
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.preference.PreferenceManager
import com.streamflixreborn.streamflix.R
import kotlinx.coroutines.*
import java.lang.ref.WeakReference

/**
 * Explicit touch preview. No focus-triggered playback and no changes to RecyclerView
 * measurement. Official embeds retain their controls and minimum viewport; local
 * direct media can be supplied only by a trusted caller, never by a catalogue URL.
 */
internal class MobilePosterTrailer(
    private val root: View,
    private val poster: View,
    private val button: ImageButton,
    private val authorizedMedia: (() -> Uri?)? = null,
) : View.OnAttachStateChangeListener, DefaultLifecycleObserver {
    companion object {
        private var active: WeakReference<MobilePosterTrailer>? = null
        fun stopActive() { active?.get()?.stop() }
    }

    private val prefs = PreferenceManager.getDefaultSharedPreferences(root.context)
    private var owner: LifecycleOwner? = null
    private var lookup: (suspend () -> List<String>)? = null
    private var fallback: String? = null
    private var job: Job? = null
    private var host: FrameLayout? = null
    private var panel: FrameLayout? = null
    private var web: WebView? = null
    private var exo: ExoPlayer? = null
    private var texture: TextureView? = null
    private var allowed = false
    private var token = 0
    private var startX = 0
    private var startY = 0
    internal val rendered: Boolean get() = texture?.alpha == 1f && exo != null
    internal val playing: Boolean get() = exo?.isPlaying == true
    internal val position: Long get() = exo?.currentPosition ?: 0L
    internal val open: Boolean get() = active?.get() === this

    init {
        root.addOnAttachStateChangeListener(this)
        button.setOnClickListener {
            if (open) stop() else start()
        }
    }

    fun bind(enabled: Boolean, fallbackId: String?, finder: suspend () -> List<String>) {
        stop()
        allowed = enabled
        lookup = finder
        fallback = fallbackId
        updateButton(false)
    }

    fun setAllowed(enabled: Boolean) {
        if (!enabled) stop()
        allowed = enabled
        updateButton(open)
    }

    private fun updateButton(close: Boolean) {
        button.visibility = if (allowed && prefs.getBoolean(TrailerPreviewPolicy.ENABLED,true)) View.VISIBLE else View.INVISIBLE
        button.setImageResource(if (close) R.drawable.ic_mobile_poster_trailer_close else R.drawable.ic_mobile_poster_trailer_play)
        button.contentDescription = root.context.getString(if (close) R.string.mobile_poster_trailer_close else R.string.mobile_poster_trailer_play)
    }

    private fun eligible(generation: Int): Boolean =
        generation == token && open && allowed && root.isAttachedToWindow && root.hasWindowFocus() &&
            root.isShown && owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true

    private fun start() {
        if (!allowed || !prefs.getBoolean(TrailerPreviewPolicy.ENABLED,true)) return
        val lifecycleOwner = root.findViewTreeLifecycleOwner() ?: return
        if (!root.isAttachedToWindow || !root.hasWindowFocus() ||
            !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        stopActive()
        owner = lifecycleOwner
        lifecycleOwner.lifecycle.addObserver(this)
        active = WeakReference(this)
        updateButton(true)
        val generation = ++token
        val location = IntArray(2)
        poster.getLocationOnScreen(location)
        startX = location[0]; startY = location[1]
        job = lifecycleOwner.lifecycleScope.launch {
            try {
                val nativeSelected = prefs.getBoolean("VISION_NATIVE_TRAILER",false)
                val permitted = if (nativeSelected) authorizedMedia?.invoke() else null
                if (permitted != null) {
                    if (!showDirect(permitted,generation)) { unavailable(); return@launch }
                    var lastPosition = -1L
                    var lastProgress = android.os.SystemClock.elapsedRealtime()
                    while (eligible(generation) && stillAtAnchor() && exo != null) {
                        delay(300)
                        val at = position
                        if (at > lastPosition + 100) {
                            lastPosition = at
                            lastProgress = android.os.SystemClock.elapsedRealtime()
                        }
                        if (android.os.SystemClock.elapsedRealtime() - lastProgress > 15000L) {
                            unavailable()
                            break
                        }
                    }
                } else {
                    val finder = lookup
                    val found = withTimeoutOrNull(12000) {
                        withContext(Dispatchers.IO) { finder?.invoke().orEmpty() }
                    }
                    if (!eligible(generation) || !stillAtAnchor()) return@launch
                    val candidates = TrailerPreviewPolicy.trailerCandidates(found.orEmpty(),fallback)
                    if (candidates.isEmpty()) { unavailable(); return@launch }
                    if (nativeSelected) Toast.makeText(root.context,R.string.mobile_poster_trailer_official_fallback,Toast.LENGTH_SHORT).show()
                    var completed = false
                    for (id in candidates) {
                        if (!eligible(generation) || !stillAtAnchor()) break
                        val player = showOfficial(id) ?: break
                        var started = false
                        var lastProgress = android.os.SystemClock.elapsedRealtime()
                        var lastPosition = -1.0
                        while (eligible(generation) && stillAtAnchor() && web === player) {
                            delay(500)
                            val result = evaluate(player)
                            val parts = result.trim('"').split('|')
                            val state = parts.firstOrNull()?.toIntOrNull() ?: -1
                            val progress = parts.getOrNull(1)?.toDoubleOrNull() ?: 0.0
                            if (state == 0) { completed = true; break }
                            if (state == -99) break
                            if (state == 1) started = true
                            if (progress > lastPosition + 0.05 || state == 2) {
                                lastPosition = progress
                                lastProgress = android.os.SystemClock.elapsedRealtime()
                            }
                            if (android.os.SystemClock.elapsedRealtime()-lastProgress > (if(started) 15000L else 20000L)) break
                        }
                        releasePanel()
                        if (completed) break
                    }
                    if (eligible(generation) && stillAtAnchor() && !completed) unavailable()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("MobilePosterTrailer","Preview failed",failure)
                if (eligible(generation)) unavailable()
            } finally {
                if (generation == token) stop()
            }
        }
    }

    private fun dp(value: Int): Int = (value*root.resources.displayMetrics.density+0.5f).toInt()

    private fun stillAtAnchor(): Boolean {
        val location = IntArray(2)
        val visible = Rect()
        poster.getLocationOnScreen(location)
        return poster.getLocalVisibleRect(visible) && visible.width() >= poster.width/2 &&
            visible.height() >= poster.height/2 && kotlin.math.abs(location[0]-startX) < dp(4) &&
            kotlin.math.abs(location[1]-startY) < dp(4)
    }

    // A real child view, not a ViewOverlay: the official interactive controls and
    // Close button receive touch events. The poster row retains its original sizes.
    private fun makePanel(): FrameLayout? {
        var context = root.context
        while (context is android.content.ContextWrapper && context !is android.app.Activity) {
            val base = context.baseContext
            if (base === context) break
            context = base
        }
        val container = (context as? android.app.Activity)?.findViewById<FrameLayout>(android.R.id.content) ?: return null
        val visible = Rect()
        if (!container.getLocalVisibleRect(visible)) return null
        val width = minOf(visible.width(),maxOf(dp(200),poster.width*3))
        val videoHeight = maxOf(dp(200),width*9/16)
        val header = dp(48)
        val height = videoHeight+header
        if (width < dp(200) || visible.height() < height) return null
        val offset = IntArray(2)
        container.getLocationOnScreen(offset)
        val x = (startX-offset[0]-(width-poster.width)/2).coerceIn(visible.left,visible.right-width)
        val y = (startY-offset[1]).coerceIn(visible.top,visible.bottom-height)
        val parent = FrameLayout(root.context).apply {
            setBackgroundColor(Color.BLACK)
            elevation = dp(20).toFloat()
            isClickable = true
            clipChildren = true
        }
        val close = ImageButton(root.context).apply {
            setBackgroundResource(R.drawable.bg_mobile_poster_trailer)
            setImageResource(R.drawable.ic_mobile_poster_trailer_close)
            setPadding(dp(14),dp(14),dp(14),dp(14))
            contentDescription = context.getString(R.string.mobile_poster_trailer_close)
            setOnClickListener { stop() }
        }
        val body = FrameLayout(root.context)
        parent.addView(body,FrameLayout.LayoutParams(width,videoHeight).apply { topMargin=header })
        parent.addView(close,FrameLayout.LayoutParams(header,header,Gravity.TOP or Gravity.END))
        container.addView(parent,FrameLayout.LayoutParams(width,height).apply { leftMargin=x; topMargin=y })
        host = container
        panel = parent
        return body
    }

    private fun showDirect(uri: Uri, generation: Int): Boolean {
        val body = makePanel() ?: return false
        val output = TextureView(root.context).apply { alpha = 0f }
        body.addView(output,FrameLayout.LayoutParams(-1,-1))
        texture = output
        val player = ExoPlayer.Builder(root.context).build()
        exo = player
        player.setVideoTextureView(output)
        player.volume = 0f
        var videoSize = androidx.media3.common.VideoSize.UNKNOWN
        fun applyAspect() {
            if (output.width <= 0 || output.height <= 0 || videoSize.width <= 0 || videoSize.height <= 0) return
            val sourceAspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            val viewAspect = output.width.toFloat()/output.height
            val wide = prefs.getBoolean(TrailerPreviewPolicy.WIDE,false)
            val sx = if (wide) maxOf(1f,sourceAspect/viewAspect) else minOf(1f,sourceAspect/viewAspect)
            val sy = if (wide) maxOf(1f,viewAspect/sourceAspect) else minOf(1f,viewAspect/sourceAspect)
            output.setTransform(android.graphics.Matrix().apply { setScale(sx,sy,output.width/2f,output.height/2f) })
        }
        output.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyAspect() }
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                videoSize = size
                applyAspect()
            }
            override fun onRenderedFirstFrame() {
                if (!eligible(generation)) return
                applyAspect()
                output.alpha = 1f
                player.volume = TrailerPreviewPolicy.nativeAudioVolume(prefs.getBoolean(TrailerPreviewPolicy.AUDIO,true),true)
            }
            override fun onPlayerError(error: PlaybackException) { if (eligible(generation)) { unavailable(); stop() } }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED && eligible(generation)) stop() }
        })
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.playWhenReady = true
        return true
    }

    private fun showOfficial(id: String): WebView? {
        val body = makePanel() ?: return null
        val origin = "https://"+root.context.packageName
        val audio = prefs.getBoolean(TrailerPreviewPolicy.AUDIO,true)
        val captions = prefs.getBoolean(TrailerPreviewPolicy.CAPTIONS,false)
        val view = WebView(root.context).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean = request.isForMainFrame
            }
        }
        web = view
        body.addView(view,FrameLayout.LayoutParams(-1,-1))
        // Validated 11-character video ID only. No stream extraction or removal of
        // official player controls, adverts, attribution or playback restrictions.
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <style>html,body,#p{margin:0;width:100%;height:100%;background:#000}</style></head>
            <body><div id="p"></div><script src="https://www.youtube.com/iframe_api"></script><script>
            window.visionState=-1;var p;
            function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',videoId:'$id',
            playerVars:{autoplay:0,controls:1,playsinline:1,rel:0,hl:'it',cc_lang_pref:'it',cc_load_policy:${if(captions) 1 else 0},origin:'$origin'},
            events:{onReady:function(e){e.target.${if(audio) "unMute" else "mute"}();e.target.playVideo();},
            onStateChange:function(e){window.visionState=e.data;},onError:function(){window.visionState=-99;}}});}
            function visionStatus(){return window.visionState+'|'+(p&&p.getCurrentTime?p.getCurrentTime():0);}
            </script></body></html>
        """.trimIndent()
        view.loadDataWithBaseURL(origin,html,"text/html","UTF-8",null)
        return view
    }

    private suspend fun evaluate(view: WebView): String =
        withTimeoutOrNull(2000) {
            suspendCancellableCoroutine<String> { continuation ->
                view.evaluateJavascript("typeof visionStatus==='function'?visionStatus():'-1|0'") { result ->
                    if (continuation.isActive) continuation.resumeWith(Result.success(result.orEmpty()))
                }
            }
        }.orEmpty()

    private fun unavailable() {
        Toast.makeText(root.context,R.string.mobile_poster_trailer_missing,Toast.LENGTH_SHORT).show()
    }

    private fun releasePanel() {
        web?.let { view ->
            web = null
            view.onPause(); view.stopLoading()
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            view.destroy()
        }
        exo?.let { player ->
            exo = null
            texture?.let { player.clearVideoTextureView(it) }
            player.release()
        }
        texture = null
        panel?.let { host?.removeView(it) }
        panel = null; host = null
    }

    fun stop() {
        token++
        val running = job
        job = null
        running?.cancel()
        releasePanel()
        owner?.lifecycle?.removeObserver(this)
        owner = null
        if (active?.get() === this) active = null
        updateButton(false)
    }

    override fun onPause(owner: LifecycleOwner) { stop() }
    override fun onDestroy(owner: LifecycleOwner) { stop() }
    override fun onViewAttachedToWindow(v: View) { updateButton(false) }
    override fun onViewDetachedFromWindow(v: View) { stop() }
}

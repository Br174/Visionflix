package com.streamflixreborn.streamflix.providers

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.*
import com.streamflixreborn.streamflix.StreamFlixApp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONTokener
import org.jsoup.Jsoup
import java.net.URI
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

/** One catalogue viewport per type. No player, native bridge or user interaction. */
internal object Lab195ScrollArchive {
    private class Session(val url: String, val view: WebView) {
        val gate = Mutex()
        val handler = Handler(Looper.getMainLooper())
        val expire = Runnable {
            active.entries.removeAll { it.value === this@Session }
            view.stopLoading()
            view.destroy()
        }
    }

    private val active = mutableMapOf<Boolean, Session>()

    @SuppressLint("SetJavaScriptEnabled")
    private fun open(url: String): Session {
        val origin = URI(url)
        require(origin.scheme == "https" && AdaptiveSourceRules.isPublicHttpUrl(url))
        val web = WebView(StreamFlixApp.instance)
        web.settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            blockNetworkImage = true
            javaScriptEnabled = true
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val dest = request.url
                if (dest.scheme == "https" && dest.host.equals(origin.host, true) &&
                    dest.port == origin.port) return null
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(byteArrayOf()))
            }
        }
        val mode = View.MeasureSpec.EXACTLY
        web.measure(View.MeasureSpec.makeMeasureSpec(1080, mode), View.MeasureSpec.makeMeasureSpec(1600, mode))
        web.layout(0, 0, 1080, 1600)
        web.loadUrl(url)
        return Session(url, web)
    }

    private suspend fun WebView.js(script: String): String = suspendCancellableCoroutine { continuation ->
        evaluateJavascript(script) { result ->
            if (continuation.isActive) continuation.resume(result ?: "null")
        }
    }

    // Inspect only the selected provider's own DOM. No third-party navigation or playback.
    suspend fun <T> snapshot(url: String, parse: (String) -> List<T>): List<T> =
        withContext(Dispatchers.Main.immediate) {
            val session = open(url)
            val web = session.view
            try {
                withTimeoutOrNull(8500L) {
                    var previous = ""
                    repeat(14) {
                        delay(450)
                        val result = web.js("""(function(){
                            if(!document.body || document.readyState==='loading') return '';
                            return document.documentElement.outerHTML.slice(0,2000000);
                        })()""")
                        if (result == previous || result.length < 20) return@repeat
                        previous = result
                        val found = withContext(Dispatchers.Default) {
                            val html = JSONTokener(result).nextValue() as? String ?: return@withContext emptyList<T>()
                            parse(html)
                        }
                        if (found.isNotEmpty()) return@withTimeoutOrNull found
                    }
                    emptyList<T>()
                }.orEmpty()
            } finally {
                web.stopLoading()
                web.destroy()
            }
        }

    suspend fun page(root: String, series: Boolean, number: Int, size: Int): List<Lab195Catalogue.Card> =
        withContext(Dispatchers.Main.immediate) {
            val url = root.trimEnd('/') + if (series) "/serie-tv" else "/film"
            val previous = active[series]
            if (previous != null && previous.url != url && !previous.gate.isLocked) {
                previous.handler.removeCallbacks(previous.expire)
                previous.expire.run()
            }
            val session = active.getOrPut(series) { open(url) }
            if (session.url != url) return@withContext emptyList()
            session.gate.withLock {
                session.handler.removeCallbacks(session.expire)
                try {
                    val offset = (number - 1) * size
                    val view = session.view
                    val result = withTimeoutOrNull(12_000L) {
                        var count = 0
                        var stalled = 0
                        while (count < offset + size && stalled < 18) {
                            if (count > 0) view.pageDown(true)
                            val n = view.js("""(function(){
                                const cards=document.querySelectorAll('a[data-kind][data-title][href]');
                                if(cards.length && cards.length < ${offset + size}){
                                    cards[cards.length-1].scrollIntoView(false);
                                    window.scrollTo(0,document.documentElement.scrollHeight);
                                    window.dispatchEvent(new Event('scroll'));
                                }
                                return cards.length;
                            })()""").toIntOrNull() ?: 0
                            stalled = if (n > count) 0 else stalled + 1
                            count = n
                            if (count < offset + size) delay(240)
                        }
                        if (count <= offset) return@withTimeoutOrNull ""
                        val json = view.js("""Array.from(document.querySelectorAll('a[data-kind][data-title][href]'))
                            .slice($offset,${offset+size}).map(a=>a.outerHTML).join('')""")
                        JSONTokener(json).nextValue() as? String
                    }
                    if (result.isNullOrBlank()) emptyList()
                    else withContext(Dispatchers.Default) {
                        Lab195Catalogue.read(Jsoup.parse(result, root), root, series)
                    }
                } finally {
                    session.handler.postDelayed(session.expire, 300_000L)
                }
            }
        }
}

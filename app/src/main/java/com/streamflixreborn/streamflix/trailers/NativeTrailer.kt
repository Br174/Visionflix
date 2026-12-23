package com.streamflixreborn.streamflix.trailers

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.TimeUnit

/** Resolves selected trailer pages. HTTPS only; no account cookies. */
internal object NativeTrailer : Downloader() {
    private val client by lazy {
        OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false).build()
    }

    override fun execute(request: Request): Response {
        val url = requireNotNull(request.url().toHttpUrlOrNull())
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        val builder = okhttp3.Request.Builder().url(url)
        request.headers().forEach { (name, values) ->
            values.forEach { builder.addHeader(name, it) }
        }
        builder.method(request.httpMethod(), request.dataToSend()?.toRequestBody())
        return client.newCall(builder.build()).execute().use {
            Response(it.code, it.message, it.headers.toMultimap(), it.body?.string(), it.request.url.toString())
        }
    }

    private val cache = NativeTrailerMemoryCache()
    // Limit concurrent blocking extractor requests across rapidly recycled TV cards.
    private val slots = java.util.concurrent.Semaphore(2)

    fun invalidate(page: String) = cache.remove(page)

    fun resolve(page: String): String? {
        cache.get(page)?.let { return it }
        // A fast focus change can temporarily occupy both extractor slots.
        // Do not turn temporary contention into a permanent silent miss.
        if (!slots.tryAcquire(1500, TimeUnit.MILLISECONDS)) {
            android.util.Log.w("VisionNativePreview", "extractor_slots_busy")
            return null
        }
        try {
            cache.get(page)?.let { return it }
            NewPipeExtractorRuntime.initialize(this)
            val streams = StreamInfo.getInfo(page).videoStreams
            val result = streams.firstOrNull {
                it.isUrl && !it.isVideoOnly && it.content.startsWith("https://")
            }?.content
            if (result == null) android.util.Log.w("VisionNativePreview", "no_compatible_muxed_stream count=${streams.size}")
            result?.let { cache.put(page, it) }
            return result
        } finally {
            slots.release()
        }
    }
}

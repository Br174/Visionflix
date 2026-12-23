package com.streamflixreborn.streamflix.trailers

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.VideoStream
import org.schabi.newpipe.extractor.stream.AudioStream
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

    private val cache = NativeTrailerMemoryCache<NativeTrailerSelection.Media>()
    // Limit concurrent blocking extractor requests across rapidly recycled TV cards.
    private val slots = java.util.concurrent.Semaphore(2)

    private fun videoOption(stream: VideoStream): NativeTrailerSelection.Option? {
        if (!stream.isUrl || stream.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP ||
            stream.format != MediaFormat.MPEG_4) return null
        val codec = stream.codec.orEmpty().lowercase(java.util.Locale.ROOT)
        if (codec.isNotBlank() && !codec.startsWith("avc1") && !codec.startsWith("avc3") &&
            !codec.startsWith("h264")) return null
        return NativeTrailerSelection.Option(stream.content, stream.height)
    }

    private fun audioOption(stream: AudioStream): NativeTrailerSelection.Option? {
        if (!stream.isUrl || stream.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP ||
            stream.format != MediaFormat.M4A) return null
        val codec = stream.codec.orEmpty().lowercase(java.util.Locale.ROOT)
        if (codec.isNotBlank() && !codec.startsWith("mp4a") && !codec.startsWith("aac")) return null
        return NativeTrailerSelection.Option(stream.content, stream.averageBitrate)
    }

    fun invalidate(page: String) = cache.remove(page)

    fun resolve(page: String): NativeTrailerSelection.Media? {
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
            // One extraction obtains all available tracks. Never retry by changing access identity.
            val info = StreamInfo.getInfo(page)
            val muxed = info.videoStreams.orEmpty().filter { !it.isVideoOnly }.mapNotNull(::videoOption)
            val video = info.videoOnlyStreams.orEmpty().filter { it.isVideoOnly }.mapNotNull(::videoOption)
            val audio = info.audioStreams.orEmpty().mapNotNull(::audioOption)
            val result = NativeTrailerSelection.select(muxed, video, audio)
            if (result == null) {
                android.util.Log.w("VisionNativePreview", "no_compatible_stream muxed=${muxed.size} video=${video.size} audio=${audio.size}")
            } else {
                android.util.Log.i("VisionNativePreview", "native_stream_mode=" + if (result.audioUrl == null) "muxed" else "split")
            }
            result?.let { cache.put(page, it) }
            return result
        } finally {
            slots.release()
        }
    }
}

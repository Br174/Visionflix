package com.streamflixreborn.streamflix.trailers

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.TimeUnit

/** Only trailer pages explicitly configured by the app. No discovery or account cookies. */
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

    fun resolve(page: String): String? {
        NewPipeExtractorRuntime.initialize(this)
        return StreamInfo.getInfo(page).videoStreams.firstOrNull {
            it.isUrl && !it.isVideoOnly && it.content.startsWith("https://")
        }?.content
    }
}

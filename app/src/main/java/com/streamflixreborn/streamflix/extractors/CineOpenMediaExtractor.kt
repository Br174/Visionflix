package com.streamflixreborn.streamflix.extractors

import com.streamflixreborn.streamflix.models.Video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Compatibility for explicit public video URLs on the three named services.
 * Does not simulate user verification or unlock encrypted/DRM/proxy sources.
 * The existing player receives a URL only when it is openly disclosed.
 */
internal object CineOpenMediaExtractor {
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(10,TimeUnit.SECONDS)
        .connectTimeout(5,TimeUnit.SECONDS)
        .readTimeout(7,TimeUnit.SECONDS)
        .build()

    suspend fun extract(link: String): Video = withContext(Dispatchers.IO) {
        val engine = CineOpenMediaPolicy.engine(link)
            ?: throw IllegalArgumentException("Sorgente non riconosciuta")
        val response = client.newCall(Request.Builder().url(link)
            .header("Accept","text/html,application/xhtml+xml").build()).execute()
        response.use {
            if (!it.isSuccessful) throw java.io.IOException("$engine: pagina autorizzata non disponibile (HTTP ${it.code})")
            val body = it.body ?: throw java.io.IOException("$engine: risposta vuota")
            val buffer = body.source()
            if (buffer.request(512L * 1024L + 1L)) throw java.io.IOException("$engine: risposta troppo grande")
            val media = CineOpenMediaPolicy.source(link,buffer.readUtf8())
                ?: throw java.io.IOException("$engine: nessun collegamento video pubblico; eventuale verifica resta sul servizio")
            val origin = URI(link).let { uri -> "${uri.scheme}://${uri.host}/" }
            Video(source = media, headers = mapOf("Referer" to origin))
        }
    }
}

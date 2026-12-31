package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Video
import org.jsoup.nodes.Element
import java.net.URI

internal object Lab203Player {
    data class Ref(val url: String, val id: String, val season: Int?, val episode: Int?)
    private val format = Regex("""^/(?:t/)?(\d{2,12})(?:/(\d{1,3})/(\d{1,4}))?/?$""")

    fun refs(scope: Element, base: String): List<Ref> =
        scope.select("a[href],iframe, [data-link], [data-src], [data-embed], [data-url]").flatMap { el ->
            if (el.closest("aside,footer,nav,.ads,.trailer,#trailer,.related,.recommendations") != null)
                return@flatMap emptyList<Ref>()
            listOf("href","src","data-link","data-src","data-embed","data-url").mapNotNull { attr ->
                val url = Lab201Playback.url(base,el.attr(attr)) ?: return@mapNotNull null
                val u = URI(url)
                if (!u.host.equals("v.vidxgo.co",true)) return@mapNotNull null
                val match = format.matchEntire(u.rawPath) ?: return@mapNotNull null
                Ref(url,match.groupValues[1],match.groupValues[2].toIntOrNull(),match.groupValues[3].toIntOrNull())
            }
        }.distinctBy { it.url }

    fun episode(doc: Element, base: String, season: Int, episode: Int): List<Video.Server> {
        val refs = refs(doc,base)
        val primary = refs.firstOrNull { it.season != null } ?: return emptyList()
        val exact = refs.filter { it.id == primary.id && it.season == season && it.episode == episode }
        val candidates = exact.map { it.url }.toMutableList()
        if (season >= 0 && episode > 0) candidates += "https://v.vidxgo.co/t/${primary.id}/$season/$episode"
        return candidates.distinct().map { Lab201Playback.server(it) }
    }

    fun groups(doc: Element, base: String): Map<Int,List<Int>> {
        val refs = refs(doc,base).filter { it.season != null }
        val main = refs.firstOrNull() ?: return emptyMap()
        val result = mutableMapOf<Int,MutableSet<Int>>()
        refs.filter { it.id == main.id }.forEach { ref ->
            result.getOrPut(requireNotNull(ref.season)) { sortedSetOf() }.add(requireNotNull(ref.episode))
        }
        val seasonLabel = Regex("""(?i)^stagione\s+(\d{1,3})$""")
        val episodeLabel = Regex("""(?i)^episodio\s+(\d{1,4})$""")
        doc.select("button,option,li,span,a,div[data-season],div[data-episode]").forEach { el ->
            if (el.closest("aside,footer,nav,.related,.recommendations") != null) return@forEach
            val label = el.ownText().trim()
            seasonLabel.matchEntire(label)?.let { result.getOrPut(it.groupValues[1].toInt()) { sortedSetOf() } }
            val num = episodeLabel.matchEntire(label)?.groupValues?.get(1)?.toIntOrNull() ?: return@forEach
            val season = el.closest("[data-season]")?.attr("data-season")?.toIntOrNull() ?: main.season ?: return@forEach
            result.getOrPut(season) { sortedSetOf() }.add(num)
        }
        return result.mapValues { it.value.toList() }
    }

    fun embedded(scope: Element, base: String): List<Video.Server> {
        val result = mutableListOf<Video.Server>()
        refs(scope,base).filter { it.season == null }.forEach { result += Lab201Playback.server(it.url) }
        scope.select("video[data-src],video source,meta[property=og:video],meta[property=og:video:url],.player a[href],.mirrors a[href],.movieplay a[href],.player [data-url],a[data-player],iframe[data-lazy]").forEach { el ->
            if (el.closest("aside,footer,nav,.ads,.trailer,#trailer,.related") != null) return@forEach
            val link = listOf("data-src","content","src","data-url","data-player","data-lazy","href")
                .firstNotNullOfOrNull { Lab201Playback.url(base,el.attr(it)) } ?: return@forEach
            if (Lab201Playback.direct(link) || Lab201Playback.bridge(link)!=null ||
                URI(link).host.removePrefix("www.").substringBefore('.') in setOf("mixdrop","maxstream","supervideo","streamtape","vixcloud","voe"))
                result += Lab201Playback.server(link)
        }
        return result.distinctBy { it.src }
    }

    fun diagnostic(error: Throwable): String {
        val causes = generateSequence(error) { it.cause }.take(6).toList()
        val message = causes.mapNotNull { it.message }.joinToString(" ")
        return when {
            causes.any { it is java.net.UnknownHostException } -> "Dominio non raggiungibile"
            causes.any { it is java.net.SocketTimeoutException } -> "Tempo di risposta scaduto"
            causes.any { it is javax.net.ssl.SSLException } -> "Connessione sicura non riuscita"
            "CBUNO_PAGE" in message -> "CBUno · Scheda non riconosciuta"
            "CBUNO_EPISODE" in message -> "CBUno · Episodio assente nella scheda"
            "CBUNO_NO_READER" in message -> "CBUno · Nessun lettore riconosciuto nella scheda"
            "ALT204_EMPTY" in message -> "Altadefinizione01 · Nessun lettore nella scheda, anche dopo la ricerca locale e il caricamento dinamico."
            Lab204Catalog.is451(error) -> "HTTP 451 · Accesso non disponibile per motivi legali"
            "RELAY_NO_MEDIA" in message -> "La pagina intermedia non ha restituito un video o un lettore compatibile"
            "HTTP 401" in message -> "Il sito richiede l’accesso (401)"
            "HTTP 410" in message -> "Collegamento scaduto (410)"
            "HTTP 403" in message -> "Accesso rifiutato dal sito (403)"
            "HTTP 404" in message -> "Pagina non trovata (404)"
            "HTTP 429" in message -> "Troppe richieste (429)"
            "No extractors" in message -> "Lettore non supportato"
            "audio" in message.lowercase() -> "Traccia audio non compatibile"
            "CBUNO_EXTRACTION" in message -> "CBUno · Lettore trovato, estrazione video fallita"
            else -> "Flusso video non recuperato"
        }
    }

    fun animeEpisode(id: String) = id.substringAfterLast('/',"").takeIf { it.matches(Regex("[0-9]{1,14}")) }
    fun embedUrl(raw: String, base: String): String? {
        val text = raw.trim().trim('"').replace("\\/","/")
        if (!text.startsWith("//") && !text.startsWith("https://") && !text.startsWith("http://")) return null
        return Lab201Playback.url(base,text)
    }
}

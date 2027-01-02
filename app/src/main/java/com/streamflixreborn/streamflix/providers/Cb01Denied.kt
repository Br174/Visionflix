package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Movie
import retrofit2.HttpException

internal class Cb01Denied private constructor(
    private val stage: Stage, private val host: String, val saved: Movie?
) : Exception("CB01 · Accesso rifiutato (403). Apri Dettagli errore.") {
    enum class Stage(val label: String) {
        PAGE("Pagina del film"), SEARCH("Ricerca nel catalogo"),
        RESULT("Pagina trovata nel catalogo"), METADATA("Scheda TMDB")
    }

    fun report(screen: String): String {
        val origin = when {
            screen.contains("favorite", true) -> "Preferiti"
            screen.contains("people", true) -> "Filmografia"
            screen.contains("search", true) -> "Ricerca"
            screen.contains("history", true) -> "Cronologia"
            screen.contains("home", true) -> "Home"
            screen.contains("genre", true) -> "Genere"
            screen.contains("movies", true) -> "Catalogo film"
            screen.contains("movie", true) -> "Altra scheda film"
            else -> "Non identificata"
        }
        return "CB01 · HTTP 403\nFase: ${stage.label}\nDominio: $host\nSchermata precedente: $origin" +
            if (saved != null) "\n\nÈ disponibile una scheda salvata. La riproduzione richiede il servizio online." else ""
    }

    companion object {
        suspend fun <T> check(id: String, local: Movie?, stage: () -> Stage,
                              request: suspend () -> T): T {
            try {
                return request()
            } catch (e: HttpException) {
                if (e.code() != 403) throw e
                val host = e.response()?.raw()?.request?.url?.host ?: "Non disponibile"
                val card = local?.takeIf { it.id == id && it.title.isNotBlank() }
                throw Cb01Denied(stage(), host, card)
            }
        }
    }
}

package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import kotlinx.coroutines.*

internal object Lab195ProviderCheck {
    private data class Sample(val id: String, val title: String)

    private suspend fun section(provider: Provider, tv: Boolean): String {
        if (tv && !Provider.supportsTvShows(provider) || !tv && !Provider.supportsMovies(provider))
            return "non previsto"
        val seen = hashSetOf<String>()
        val counts = mutableListOf<String>()
        var last: Sample? = null
        for (page in 1..4) {
            val cards = try {
                withTimeoutOrNull(15_000L) {
                    if (tv) provider.getTvShows(page).map { Sample(it.id, it.title) }
                    else provider.getMovies(page).map { Sample(it.id, it.title) }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
            if (cards == null) { counts.add("errore"); continue }
            val fresh = cards.filter { it.id.isNotBlank() && seen.add(it.id) }
            counts.add(if (cards.isNotEmpty() && fresh.isEmpty()) "ripetuta" else fresh.size.toString())
            fresh.firstOrNull { it.title.isNotBlank() }?.let { last = it }
        }
        val example = last
        val lookup = if (example == null) "senza campione" else try {
            val found = withTimeoutOrNull(12_000L) {
                provider.search(example.title, 1).any {
                    when (it) {
                        is Movie -> !tv && (it.id == example.id || it.title.equals(example.title, true))
                        is TvShow -> tv && (it.id == example.id || it.title.equals(example.title, true))
                        else -> false
                    }
                }
            }
            when (found) {
                true -> "trovato"
                false -> "assente in prima pagina"
                null -> "tempo scaduto"
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { "errore" }
        return counts.joinToString(" / ") + " · Ricerca " + lookup
    }

    suspend fun report(provider: Provider): String = withContext(Dispatchers.IO) {
        if (provider is IptvProvider) return@withContext "TV in diretta, senza archivio Film e Serie TV"
        val movies = section(provider, false)
        val shows = section(provider, true)
        "Film  $movies\nSerie TV  $shows"
    }
}

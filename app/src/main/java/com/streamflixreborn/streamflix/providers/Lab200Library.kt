package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.utils.ParentalControlUtils
import kotlinx.coroutines.*

internal object Lab200Library {
    const val FILM = "vv:catalog:movies"
    const val SERIES = "vv:catalog:series"

    fun menu(movies: Boolean, series: Boolean, genres: List<Genre>): List<Genre> = buildList {
        if (movies) add(Genre(FILM,"Tutti i film"))
        if (series) add(Genre(SERIES,"Tutte le serie"))
        addAll(genres.filter { it.name.isNotBlank() && it.id.isNotBlank() && it.id != FILM && it.id != SERIES }
            .distinctBy { it.id.trimEnd('/') })
    }

    fun genreLinks(doc: org.jsoup.nodes.Document, root: String): List<Genre> {
        val known = setOf("azione","animazione","avventura","biografico","commedia","crime","documentario","drammatico","famiglia","fantascienza","fantasy","guerra","horror","musica","musical","mistero","romantico","sentimentale","sport","storico","thriller","western","giallo","popolari","cinema","romance","commedie","fantastico")
        return doc.select("a[href]").mapNotNull { a ->
            val url = a.absUrl("href")
            val title = a.text().trim()
            if (title.isBlank() || title.length > 44 || !AdaptiveSourceRules.matchesSameHost(doc.location(),url)) return@mapNotNull null
            val path = runCatching { java.net.URI(url).rawPath }.getOrNull() ?: return@mapNotNull null
            if (path.trim('/').lowercase() !in known && !Regex("^/(genre|genere|categoria|category)/[^/]+/?$").matches(path)) return@mapNotNull null
            Genre(root.trimEnd('/')+path,title)
        }.distinctBy { it.id.trimEnd('/') }
    }

    fun key(item: AppAdapter.Item) = when(item) {
        is Movie -> "m:"+item.id
        is TvShow -> "t:"+item.id
        else -> item.toString()
    }

    suspend fun genre(provider: Provider, id: String, page: Int): Genre = when(id) {
        FILM -> Genre(id,"Tutti i film",provider.getMovies(page))
        SERIES -> Genre(id,"Tutte le serie",provider.getTvShows(page))
        else -> provider.getGenre(id,page)
    }

    suspend fun home(provider: Provider, publish: suspend (List<Category>)->Unit) = coroutineScope {
        if(provider === ToonItaliaProvider) {
            val rows=provider.getHome()
            publish(listOf(Category("Esplora il catalogo",menu(true,true,emptyList())))+rows)
            return@coroutineScope
        }
        val restricted = java.util.concurrent.atomic.AtomicBoolean(false)
        val sections = linkedMapOf<Int,List<Category>>()
        val updates = kotlinx.coroutines.channels.Channel<Pair<Int,List<Category>>>(4)
        suspend fun load(slot: Int, block: suspend () -> List<Category>) {
            val rows = try { withTimeoutOrNull(25000L) { block() }.orEmpty() }
                catch (cancel: CancellationException) { throw cancel }
                catch (e: Exception) {
                    if (Lab204Catalog.is451(e)) restricted.set(true)
                    emptyList()
                }
            updates.send(slot to rows.filter { it.list.isNotEmpty() })
        }
        val movies = Provider.supportsMovies(provider)
        val series = Provider.supportsTvShows(provider)
        launch { load(0) { provider.getHome() } }
        launch { load(1) {
            val genres = if (provider is EuroBase) listOf(Genre("euro:archive","Archivio serie TV")) else try { withTimeoutOrNull(9000L) { provider.search("",1).filterIsInstance<Genre>() }.orEmpty() }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { emptyList() }
            listOf(Category("Esplora il catalogo", menu(movies,series,genres)))
        } }
        launch { load(2) { if (movies) listOf(Category("Archivio film",provider.getMovies(1))) else emptyList() } }
        launch { load(3) { if (series) listOf(Category("Archivio serie TV",provider.getTvShows(1))) else emptyList() } }
        repeat(4) {
            val (slot,rows) = updates.receive()
            sections[slot] = rows
            val original = sections[0].orEmpty()
            val archives = (sections[2].orEmpty()+sections[3].orEmpty())
            val base = original.filterNot { row ->
                row.name in setOf("Film","Serie TV","Serie") && archives.any {
                    it.list.map(::key) == row.list.map(::key)
                }
            }
            val index = sections[1].orEmpty()
            val all = base.filter { it.name==Category.FEATURED } + index +
                base.filterNot { it.name==Category.FEATURED } + archives
            if (all.any { row -> row.list.any { it is Movie || it is TvShow } }) publish(all)
        }
        if (sections.values.flatten().none { row -> row.list.any { it is Movie || it is TvShow } }) {
            val index = sections[1].orEmpty()
            if (restricted.get()) throw java.io.IOException(Lab204Catalog.blocked(provider.name))
            if (provider !is EuroBase && index.any { it.list.size > 2 }) publish(index)
            else throw java.io.IOException(provider.name + " · Catalogo non disponibile. Riprova o aggiorna l'indirizzo.")
        }
        Unit
    }
}

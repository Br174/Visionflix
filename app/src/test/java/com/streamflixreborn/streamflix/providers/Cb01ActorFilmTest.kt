package com.streamflixreborn.streamflix.providers

import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class Cb01ActorFilmTest {
    private val root = "https://cb01one.space"
    private val id = "tmdb-movie:123"
    private fun card(path: String, title: String) =
        """<div class="card mp-post horizontal"><h3 class="card-title"><a href="$path">$title</a></h3></div>"""

    @Test fun onlyActorFilmOnSelectedDomain() {
        assertTrue(Cb01ActorFilm.applies("CB01", root, id))
        assertFalse(Cb01ActorFilm.applies("CBUno", root, id))
        assertFalse(Cb01ActorFilm.applies("CB01", "https://cb01one.live", id))
        assertFalse(Cb01ActorFilm.applies("CB01", root + ".example", id))
        for (other in listOf("123", "tmdb-directed-movie:123", "tmdb-tv:123", root + "/film/"))
            assertFalse(Cb01ActorFilm.applies("CB01", root, other))
    }

    @Test fun picksOnlyExactMovieAndYear() = runBlocking {
        val link = Cb01ActorFilm.find(root, "La città", "2024-06-10") {
            assertEquals("La città", it)
            Jsoup.parse(card("/old/", "La città (1998)") + card("/sequel/", "La città 2 (2024)") +
                card("/correct/", "La Citta [HD] (2024)") + card("/correct/", "La città (2024)"))
        }
        assertEquals(root + "/correct/", link)
    }

    @Test fun ambiguousOrExternalIsNotPlayable() = runBlocking {
        val title = "Film (2024)"
        assertNull(Cb01ActorFilm.find(root, "Film", "2024") {
            Jsoup.parse(card("/a/", title) + card("/b/", title))
        })
        assertNull(Cb01ActorFilm.find(root, "Film", "2024") {
            Jsoup.parse(card("https://example.org/a", title) + card("/serietv/a/", title))
        })
    }

    @Test fun missingYearOrOtherHostNeverSearches() = runBlocking {
        assertNull(Cb01ActorFilm.find(root, "Film", "") { error("unexpected search") })
        assertNull(Cb01ActorFilm.find("https://example.org", "Film", "2024") { error("unexpected search") })
    }

    @Test fun oldFavouritesAndHistoryNeverUseNumericUrls() = runBlocking {
        for (key in listOf("123", id, "tmdb-directed-movie:123")) {
            val calls = mutableListOf<String>()
            Cb01ActorFilm.page(root, key, "Film", "2024", {
                calls.add(it)
                Jsoup.parse("ok")
            }, { Jsoup.parse(card("/correct/", "Film (2024)")) })
            assertEquals(listOf(root + "/correct/"), calls)
        }
    }

    @Test fun directMovieAndOldDomainUseCurrentPage() = runBlocking {
        for (key in listOf("/film/", "https://cb01one.live/film/", root + "/film/")) {
            Cb01ActorFilm.page(root, key, "", "", {
                assertEquals(root + "/film/", it)
                Jsoup.parse("ok")
            }, { error("unexpected search") })
        }
    }

    private fun failure(code: Int) = retrofit2.HttpException(
        retrofit2.Response.error<String>(code, "".toResponseBody()))

    @Test fun savedMovieMovedAfter404() = runBlocking {
        val calls = mutableListOf<String>()
        Cb01ActorFilm.page(root, "/old/", "Film", "2024", {
            calls.add(it)
            if (it.endsWith("/old/")) throw failure(404)
            Jsoup.parse("ok")
        }, { Jsoup.parse(card("/new/", "Film (2024)")) })
        assertEquals(listOf(root + "/old/", root + "/new/"), calls)
    }

    @Test fun accessDeniedStopsImmediately() = runBlocking {
        var count = 0
        try {
            Cb01ActorFilm.page(root, "/film/", "Film", "2024", {
                count++
                throw failure(403)
            }, { error("unexpected search") })
            fail("expected denial")
        } catch (e: retrofit2.HttpException) { assertEquals(403, e.code()) }
        assertEquals(1, count)
    }

    @Test fun singleUsePageBoundToMovieHostAndTime() {
        var now = 0L
        val cache = Cb01ActorFilm.RecentPage { now }
        val doc = Jsoup.parse("ok")
        cache.remember(root, id, doc)
        assertSame(doc, cache.take(root, id))
        assertNull(cache.take(root, id))
        cache.remember(root, id, doc)
        assertNull(cache.take(root, "other"))
        cache.remember(root, id, doc)
        assertNull(cache.take("https://cb01one.live", id))
        cache.remember(root, id, doc)
        now = 91_000_000_000L
        assertNull(cache.take(root, id))
    }
}

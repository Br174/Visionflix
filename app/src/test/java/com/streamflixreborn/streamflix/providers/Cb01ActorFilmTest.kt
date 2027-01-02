package com.streamflixreborn.streamflix.providers

import kotlinx.coroutines.runBlocking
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
}

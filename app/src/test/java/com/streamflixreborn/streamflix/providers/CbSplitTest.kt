package com.streamflixreborn.streamflix.providers

import org.junit.Assert.*
import org.junit.Test
import org.jsoup.Jsoup
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow

class CbSplitTest {
    @Test fun staleOrOverlappingAddresses() {
        for (old in listOf("https://cb01official.uno", "https://same.example")) {
            assertEquals(CbAddresses.ONE, CbAddresses.resolve("CB01", old, old))
            assertEquals(CbAddresses.UNO, CbAddresses.resolve("CBUno", old, old))
        }
        assertEquals("https://new.example", CbAddresses.resolve("CBUno","https://new.example", CbAddresses.ONE))
    }
    @Test fun feedCollision() {
        val feed = """{"providers":{"CB01":{"baseUrl":"https://same.example"},"CBUno":{"baseUrl":"https://www.same.example"},"GuardaSerie":{"baseUrl":"https://third.example"}}}"""
        assertEquals(listOf("GuardaSerie"), TvEngineGroupPolicy.parseFeed(feed).map { it.engine })
        assertEquals(3, TvEngineGroupPolicy.parseFeed(feed.replace("www.same", "another")).size)
    }
    @Test fun mixedResults() {
        val doc = Jsoup.parse("""<article><h2><a href="/film.html">Film</a></h2></article>
          <article><h2><a href="/serie-tv/one.html">Serie</a></h2></article>""","https://test.example/")
        val result = CBUnoProvider.items(doc, null)
        assertEquals(2, result.size)
        assertEquals("https://test.example/film.html", (result.first() as Movie).id)
        assertTrue(result.last() is TvShow)
    }
}

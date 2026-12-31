package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class CbUnoSeriesTest {
    @Test fun followsActiveDomainAndPagination() {
        assertEquals("https://a.example/serie-tv-streaming/", CbUnoPage.seriesUrl("https://a.example/",1))
        assertEquals("https://b.example/serie-tv-streaming/page/2/", CbUnoPage.seriesUrl("https://b.example",2))
    }

    @Test fun postersTitlesAndNoSidebarDuplicates() {
        val doc = Jsoup.parse("""<div id="dle-content"><div><a href="/abc.html"><img data-src="/a.jpg"></a>
            <h3><a href="/abc.html">Serie prova - Stagione 3 [HDTV]</a></h3></div>
            <h3><a href="/abc.html">Serie prova - Stagione 3</a></h3>
            <aside><h3><a href="/other.html">Altro - Stagione 2</a></h3></aside></div>""", "https://a.example/")
        val item = CbUnoPage.series(doc).single()
        assertEquals("https://a.example/abc.html", item.id)
        assertEquals("https://a.example/a.jpg", item.poster)
        assertTrue(item.title.contains("Stagione 3"))
    }

    @Test fun namedEpisodesUseTheSeasonOfThePage() {
        val doc = Jsoup.parse("""<h1>Serie - Stagione 4</h1><ul>
            <li><a>Episodio 1</a><ul><li>Lettore</li></ul></li>
            <li><a>Episodio 2</a><ul><li>Secondo lettore</li></ul></li></ul>
            <aside><li>Episodio 7</li></aside>
            <div data-season="3"><div data-episode="2"></div></div>""")
        val rows = CbUnoPage.rows(doc)
        assertEquals(setOf(4 to 1,4 to 2,3 to 2),rows.keys)
        assertTrue(rows.getValue(4 to 2).single().text().contains("Secondo lettore"))
    }
}

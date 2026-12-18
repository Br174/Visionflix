package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Video
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class Lab204NativeTest {
    private val page = "https://altadefinizionex.press/azione/28104-la-gabbia-streaming.html"
    private val movie = Video.Type.Movie(page,"Film","2026","",null)
    @Test fun lazyPlayer() {
        val doc = Jsoup.parse("""<div data-iframe="//v.vidxgo.co/32558705"></div>""",page)
        assertEquals("https://v.vidxgo.co/32558705",Lab204Alta.discover(doc,page,movie).single().src)
    }
    @Test fun playerInConfiguration() {
        val doc = Jsoup.parse("""<script>const item={"player":"https:\/\/v.vidxgo.co\/32558705"};</script>""",page)
        assertEquals("https://v.vidxgo.co/32558705",Lab204Alta.discover(doc,page,movie).single().src)
    }
    @Test fun excludeRelatedAndSeries() {
        val doc = Jsoup.parse("""<aside><a href="//v.vidxgo.co/32558705">Other</a></aside>
            <a href="https://v.vidxgo.co/28288478/1/1?se=0">La gabbia - Player</a>""",page)
        assertTrue(Lab204Alta.discover(doc,page,movie).isEmpty())
    }
    @Test fun articleHasNewCategory() {
        val old = "/serie-tv/28104-la-gabbia-streaming.html"
        assertEquals(page,Lab204Alta.match(old,"La gabbia",null,true,listOf(Lab204Alta.Hit(page,"La gabbia",null,true))))
    }
    @Test fun rejectRemakesAndAmbiguity() {
        val rows = listOf(Lab204Alta.Hit("a","Film",1970,false),Lab204Alta.Hit("b","Film",2026,false))
        assertEquals("b",Lab204Alta.match("old","Film Streaming ITA - Altadefinizione",2026,false,rows))
        assertNull(Lab204Alta.match("old","Film",null,false,rows))
        assertNull(Lab204Alta.match("old","Film",2026,true,rows))
        assertNull(Lab204Alta.match("old","Film",2026,false,rows+Lab204Alta.Hit("c","Film",2026,false)))
    }
    @Test fun singleEuroEntry() {
        assertEquals("Eurostreaming",EuroStreamingProvider.name)
        assertTrue(EuroStreamingProvider.usesFilmArchive("https://eurostreaming.design/detail/film-123-film"))
        assertFalse(EuroStreamingProvider.usesFilmArchive("https://eurostreamings.digital/frisco-king/#s1e1"))
    }
    @Test fun archiveHome() {
        val html = """<h2><a href="/detail/film-969681-spider-man-brand-new-day">Spider-Man</a></h2>
            <h2><a href="/detail/tv-94997-house-of-the-dragon">House of the Dragon</a></h2>"""
        assertEquals(listOf(true,false),EuroPages.cards(Jsoup.parse(html,"https://eurostreaming.design/"),true).map { it.movie })
    }
    @Test fun relayAndNoForeignNavigation() {
        val url="https://clicka.cc/delta/example"
        val doc=Jsoup.parse("""<a href="https://deltabit.example/embed/abc">Guarda</a>
            <a href="https://other.example/catalog">Other</a><aside><a href="/abc.mp4">Ads</a></aside>""",url)
        assertEquals("https://deltabit.example/embed/abc",Lab201Playback.relayLinks(doc,url).single().src)
    }
}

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

    @Test fun filmArticleWithLazyPoster() {
        val root="https://guardaplay.example"
        val doc=Jsoup.parse("""<article><h2><a href="/film/example/">Film</a></h2><img data-lazy-src="/cover.png"></article>""",root)
        val item=Lab204Catalog.films(doc,root).single()
        assertEquals("https://guardaplay.example/cover.png",item.poster)
    }
    @Test fun seriesWithSeparateImage() {
        val root="https://guardaseriex.example"
        val doc=Jsoup.parse("""<article><img data-original="/cover.png"><a href="/serie/example/">Serie</a></article>""",root)
        assertEquals("$root/cover.png",Lab202Series.cards(doc,root).single().poster)
    }
    @Test fun liveUsesProvidedUrl() {
        assertEquals("https://vavoo.to/channel/99",Lab204Catalog.channelUrl("https://vavoo.to","55","https://vavoo.to/channel/99"))
        assertEquals("https://vavoo.to/channel/12",Lab204Catalog.channelUrl("https://vavoo.to","55","/channel/12"))
    }
    @Test fun legalStatusIsNotEmptyCatalogue() {
        assertTrue(Lab204Catalog.is451(java.io.IOException("HTTP 451")))
        assertFalse(Lab204Catalog.is451(java.io.IOException("HTTP 404")))
    }

    @Test fun feedWinsOverOldWorkingMirror() {
        assertEquals("new", Lab204Catalog.preferred("old",listOf("new"),listOf("old","new")))
        assertEquals("old", Lab204Catalog.preferred("old",listOf("new","old"),listOf("old")))
        assertEquals("old", Lab204Catalog.preferred("old",emptyList(),listOf("old")))
        assertNull(Lab204Catalog.preferred("old",emptyList(),emptyList()))
    }

    @Test fun guardaOrgCatalog() {
        val root=Lab204Guarda.root
        val doc=Jsoup.parse("""<a href="/film-streaming/tt18469946">10.0 Stessi battiti 2022</a>
        <a href="/serie-tv-streaming/tt7678620"><img alt="Bluey" data-src="/poster.jpg"></a>
        <a href="/serie-tv-streaming/tt7678620">Bluey</a>
        <a href="https://other.example/film-streaming/tt7654">Foreign</a>""",root)
        val rows=Lab204Guarda.cards(doc,root)
        assertEquals(2,rows.size)
        assertEquals("Stessi battiti",(rows[0] as com.streamflixreborn.streamflix.models.Movie).title)
        assertEquals("Bluey",(rows[1] as com.streamflixreborn.streamflix.models.TvShow).title)
        assertEquals(root+"/poster.jpg",(rows[1] as com.streamflixreborn.streamflix.models.TvShow).poster)
        assertEquals(root+"/films?page=63",Lab204Guarda.listing(root,"films",63))
    }
    @Test fun guardaSeasonCounts() {
        assertEquals(mapOf(1 to 52,2 to 51,3 to 50),Lab204Guarda.counts(Jsoup.parse("Stagione 1 52 Episodi Stagione 2 51 Episodi Stagione 3 50 Episodi")))
    }
    @Test fun guardaOldEndpoint() {
        assertNull(Lab204Guarda.migrate("GuardaFlix","https://guardaplay.store"))
        assertEquals("https://custom.example",Lab204Guarda.migrate("GuardaFlix","https://custom.example"))
    }
}

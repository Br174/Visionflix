package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class Lab203PlayerTest {
    private val base = "https://altadefinizionex.example/azione/101-titolo.html"
    private val page = Jsoup.parse("""<button>Stagione 1</button><button>Stagione 2</button>
        <span>Episodio 1</span><span>Episodio 2</span><a href="https://v.vidxgo.co/28288478/1/1?se=0">Player</a>""",base)
    @Test fun filmPlayerAnchor() {
        val doc = Jsoup.parse("""<a href="https://v.vidxgo.co/32558705">Player</a>""",base)
        assertEquals("https://v.vidxgo.co/32558705",Lab201Playback.links(doc,base).single().src)
    }
    @Test fun seriesKeepsQuery() {
        assertEquals("https://v.vidxgo.co/28288478/1/1?se=0",Lab203Player.episode(page,base,1,1).first().src)
    }
    @Test fun neverPlaysFirstForAnotherEpisode() {
        val links = Lab203Player.episode(page,base,2,3)
        assertEquals("https://v.vidxgo.co/t/28288478/2/3",links.single().src)
    }
    @Test fun seasonGroupingDoesNotCopyUnrelatedEpisodes() {
        assertEquals(mapOf(1 to listOf(1,2),2 to emptyList<Int>()),Lab203Player.groups(page,base))
    }
    @Test fun rejectUnrelatedCards() {
        val doc = Jsoup.parse("""<a href="https://v.vidxgo.co.other.example/234">Fake</a>
            <aside><a href="https://v.vidxgo.co/304">Other</a></aside>""",base)
        assertTrue(Lab203Player.refs(doc,base).isEmpty())
    }
    @Test fun nativeMirrorWithProtocolRelativeAddress() {
        val doc = Jsoup.parse("""<div class="mirrors"><a href="//clicka.cc/mix/abc">Mirror</a></div>""",base)
        assertEquals("https://clicka.cc/mix/abc",Lab201Playback.links(doc,base).single().src)
    }
    @Test fun videoMetadataAndLazyVideo() {
        val doc = Jsoup.parse("""<meta property="og:video" content="/master.m3u8?x=1"><video data-src="/a.mp4"></video>""",base)
        assertEquals(2,Lab201Playback.links(doc,base).size)
    }
    @Test fun animeUsesServerEpisodeId() {
        assertEquals("82731",Lab203Player.animeEpisode("200-title-121-240/82731"))
        assertNull(Lab203Player.animeEpisode("200-title-121-240"))
        assertNull(Lab203Player.embedUrl("Pagina non disponibile",base))
        assertEquals("https://player.example/abc",Lab203Player.embedUrl("//player.example/abc",base))
    }
    @Test fun noTokensInFailureReport() {
        val report = Lab203Player.diagnostic(java.io.IOException("HTTP 403 https://example.org/a?token=secret"))
        assertTrue("403" in report)
        assertFalse("secret" in report)
    }
}

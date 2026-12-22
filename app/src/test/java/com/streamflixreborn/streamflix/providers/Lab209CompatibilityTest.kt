package com.streamflixreborn.streamflix.providers

import org.junit.Test
import org.junit.Assert.*
import org.jsoup.Jsoup

class Lab209CompatibilityTest {
    @Test fun manualAddress() {
        assertEquals("https://example.org",Lab209Compatibility.manual(" example.org/ "))
        assertEquals("https://example.org/app",Lab209Compatibility.manual("https://example.org/app/"))
        assertNull(Lab209Compatibility.manual("file:///download"))
        assertNull(Lab209Compatibility.manual("http://127.0.0.1"))
        assertNull(Lab209Compatibility.manual("https://user:password@example.org"))
    }
    @Test fun kinds() {
        val root="https://example.org"
        val doc=Jsoup.parse("""<a href="/abc" data-kind="film" data-title="Film"></a>
            <a href="/def" data-kind="series" data-title="Serie"></a>""",root)
        assertEquals("Film",Lab195Catalogue.read(doc,root,false).single().title)
        assertEquals("Serie",Lab195Catalogue.read(doc,root,true).single().title)
    }
    @Test fun metadata() {
        val doc=Jsoup.parse("""<main><h1>Prova (2021)</h1><div class="cast"><a href="/actors/1">Attore</a></div>
        <div class="trama">Testo</div><div class="poster"><img src="/image.jpg"></div></main>""","https://example.org/abc")
        assertEquals("Prova",Lab209Compatibility.altaTitle(doc,"Altro"))
        assertEquals("Testo",Lab209Compatibility.overview(doc))
        assertEquals("Attore",Lab209Compatibility.actors(doc).single().second)
        assertEquals("https://example.org/image.jpg",Lab209Compatibility.poster(doc))
    }
    @Test fun logos() {
        val doc=Jsoup.parse("""<link rel="icon" href="/icon.png"><header><img class="custom-logo" src="/brand.png"></header>""","https://example.org/")
        assertEquals("https://example.org/brand.png",Lab209Logos.icons(doc).first())
    }
    @Test fun formats() {
        assertEquals("application/x-mpegURL",Lab209Compatibility.mime("https://example.org/live","hls"))
        assertEquals("application/dash+xml",Lab209Compatibility.mime("https://example.org/live.mpd?token=1",null))
        assertEquals("video/mp4",Lab209Compatibility.mime("https://example.org/media","video/mp4; charset=UTF-8"))
        assertTrue(Lab201Playback.direct("https://example.org/x.mpd"))
        assertNull(Lab209Compatibility.mime("https://example.org/live",null))
    }
    @Test fun httpFailure() {
        assertTrue(Lab203Player.diagnostic(java.io.IOException("HTTP 403")).contains("403"))
    }
}

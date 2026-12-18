package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Video
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import org.jsoup.Jsoup

class Lab202ScopeTest {
    private val own = Video.Server("server","Lettore")
    private val other = Video.Server("visionflix-fallback://altro","Altra fonte")
    private val addon = Video.Server("vv-addon:test","Esterno")
    @Test fun emptyNativeNeverSearchesElsewhere() = runBlocking {
        assertTrue(Lab202Scope.collect(false,native={emptyList()},others={error("cross-provider")}).isEmpty())
    }
    @Test fun nativeFailureStops() = runBlocking {
        var calls = 0
        val error = runCatching { Lab202Scope.collect(false,native={error("pagina")},others={calls++; listOf(other)}) }
        assertTrue(error.isFailure)
        assertEquals(0,calls)
    }
    @Test fun nativeRejectsMixedSources() = runBlocking {
        assertEquals(listOf(own),Lab202Scope.collect(false,native={listOf(own,addon,other,own)},others={error("foreign")}))
    }
    @Test fun explicitRequestOnly() = runBlocking {
        assertEquals(listOf(other),Lab202Scope.collect(true,native={error("native")},others={listOf(own,other)}))
    }
    @Test fun tmdbItalianOnly() = runBlocking {
        assertFalse(Lab202Scope.automatic(false,"it"))
        assertFalse(Lab202Scope.automatic(true,"en"))
        assertTrue(Lab202Scope.automatic(true,"it-IT"))
        assertEquals(listOf(own,other),Lab202Scope.collect(false,true,{listOf(own)},{listOf(other)}))
    }
    @Test fun noForeignCards() {
        val root = "https://guardaseriex.example"
        val doc = Jsoup.parse("""<a href="/commedia/123-serie.html">Serie</a>
        <a href="https://altadefinizionex.example/film/444-film.html">Film</a>""",root)
        assertEquals("Serie",Lab202Series.cards(doc,root).single().title)
        assertTrue(runCatching { Lab201Playback.page(root,"https://cb01.example/title","GuardaSerie") }.isFailure)
    }
    @Test fun exactSeasonAndEpisode() {
        val doc = Jsoup.parse("""<ul><li><a data-num="1×01" data-link="/first">1</a></li>
            <li><a data-num="2×01" data-link="/second">1</a></li></ul>""")
        assertEquals(setOf(1,2),Lab202Series.episodes(doc).keys)
        assertEquals("https://player.example/second",Lab201Playback.episode(doc,"https://player.example/",2,1).single().src)
    }
    @Test fun hidesQueryInProviderLabel() {
        assertEquals("Prova · sito.example",Lab202Scope.label("Prova","https://sito.example/page?token=secret"))
    }
}

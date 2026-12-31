package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Test
import org.junit.Assert.*
import kotlinx.coroutines.runBlocking

class CbUnoPageTest {
    private val page = "https://example.org/title.html"
    private fun parse(html: String) = Jsoup.parse(html, page)

    @Test fun movieWithNoCb01Tables() {
        val doc = parse("""<h1>Test [HD] (2026)</h1><div class="trailer"><iframe src="/teaser"></iframe></div>
          <aside><video src="/ad.mp4"></video></aside>
          <video><source src="/feature.mp4"></video><iframe data-src="/embed/1"></iframe>
          <iframe src="/embed/1"></iframe>""")
        assertEquals("Test", CbUnoPage.title(doc))
        val found = CbUnoPage.readers(doc, page, null)
        assertEquals(listOf("https://example.org/feature.mp4", "https://example.org/embed/1"), found.map { it.src })
        assertEquals(found.first().src, runBlocking { CBUnoProvider.getVideo(found.first()) }.source)
    }

    @Test fun separateEpisodes() {
        val doc = parse("""<div id="season-1"><a data-episode="2" data-link="/first.mp4">2</a></div>
            <div id="season-2"><a data-episode="2" data-link="/second.mp4">2</a></div>""")
        assertEquals("https://example.org/second.mp4", CbUnoPage.readers(doc, page, 2 to 2).single().src)
        assertEquals("CBUNO_EPISODE", runCatching { CbUnoPage.readers(doc,page,1 to 3) }.exceptionOrNull()?.message)
    }

    @Test fun noTrailerAsMovie() {
        val doc = parse("""<div class="trailer"><video src="/preview.mp4"></video></div>""")
        val error = runCatching { CbUnoPage.readers(doc,page,null) }.exceptionOrNull()
        assertEquals("CBUNO_NO_READER", error?.message)
        assertTrue(Lab203Player.diagnostic(requireNotNull(error)).contains("scheda"))
        assertTrue(Lab203Player.diagnostic(IllegalStateException("CBUNO_EXTRACTION")).contains("estrazione"))
    }
}

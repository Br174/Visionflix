package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class Lab224GuardaTest {
    private val page="https://www.guardaflix.org/film-streaming/tt123456"
    @Test fun onlyOriginalTitle() {
        assertEquals(page,Lab204Guarda.titlePage(page+"#player"))
        assertNull(Lab204Guarda.titlePage(page+"?next=https://example.com"))
        assertNull(Lab204Guarda.titlePage(page.replace(".org",".org.example.com")))
        assertNull(Lab204Guarda.titlePage(page.replace("https:","http:")))
        assertNull(Lab204Guarda.titlePage(page.replace("tt123456","%2fother")))
    }
    @Test fun mediaAndPagination() {
        val doc=Jsoup.parse("""<main>Pagina 2 di 60<video data-hls="/film.m3u8"></video>
            <div class="trailer"><video src="/preview.mp4"></video></div></main>""",page)
        assertTrue(Lab204Guarda.pageMatches(doc,2))
        assertFalse(Lab204Guarda.pageMatches(doc,3))
        assertEquals("https://www.guardaflix.org/film.m3u8",Lab204Guarda.media(doc,page).single().src)
        assertEquals("citta nuova",Lab204Guarda.key("Città - nuova"))
    }
}

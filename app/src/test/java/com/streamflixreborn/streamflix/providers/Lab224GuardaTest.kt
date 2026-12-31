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

    @Test fun exactPageReuseAndExpiry() = kotlinx.coroutines.runBlocking {
        var clock = 0L
        val pages = GuardaTitlePages { clock }
        var requests = 0
        suspend fun read(url: String) = pages.load(url) {
            requests++
            Jsoup.parse("<h1>Film</h1>", url)
        }
        read(page).select("h1").remove()
        assertEquals("Film", read(page).select("h1").text())
        assertEquals(1, requests)
        clock = 30000L
        read(page)
        read(page + "2")
        pages.clear()
        read(page + "2")
        assertEquals(4, requests)
    }

    @Test fun retryOnlyOnceFor500() = kotlinx.coroutines.runBlocking {
        for (code in listOf(500, 451)) {
            var calls = 0
            val failure = runCatching {
                GuardaTitlePages().load(page) {
                    calls++
                    throw retrofit2.HttpException(retrofit2.Response.error<String>(
                        code, okhttp3.ResponseBody.create(null, "test")))
                }
            }.exceptionOrNull()
            assertEquals(if (code == 500) 2 else 1, calls)
            if (code == 500) assertTrue(failure is java.io.IOException)
            else assertTrue(failure is retrofit2.HttpException)
        }
    }

    @Test fun persistent500KeepsOnlyTheSelectedFilm() = kotlinx.coroutines.runBlocking {
        val cards = GuardaFilmCards()
        val html = "<a href='/film-streaming/tt123456'><img alt='Film A'></a>"
        cards.remember(Lab204Guarda.cards(Jsoup.parse(html), "https://www.guardaflix.org"))
        val error = java.io.IOException("detail", retrofit2.HttpException(
            retrofit2.Response.error<String>(500, okhttp3.ResponseBody.create(null, "test"))))
        assertEquals("Film A", cards.detail(page) { throw error }.title)
        assertSame(error, runCatching { cards.detail(page + "2") { throw error } }.exceptionOrNull())
        cards.clear()
        assertSame(error, runCatching { cards.detail(page) { throw error } }.exceptionOrNull())
    }
}

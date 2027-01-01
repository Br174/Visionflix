package com.streamflixreborn.streamflix.providers

import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class Cb01MoviePageTest {
    private val root = "https://cb01one.space"
    private val old = "/old/test-film-2024/"
    private val fresh = "/new/test-film-2024/"
    private fun cards(vararg paths: String) = Jsoup.parse(paths.joinToString("") {
        "<h3 class='card-title'><a href='$it'>film</a></h3>"
    })
    private fun failure(code: Int) = HttpException(Response.error<String>(code, "".toResponseBody()))

    @Test fun resolvesSavedAndRelativeCards() {
        assertEquals(root + old + "?x=a%20b", Cb01MoviePage.resolve(root,
            "https://www.cb01one.live" + old + "?x=a%20b#abc"))
        assertEquals(root + old, Cb01MoviePage.resolve(root, old.drop(1)))
        assertNull(Cb01MoviePage.resolve(root, "https://cb01vero.online/other"))
        assertNull(Cb01MoviePage.resolve(root, "https://cb01one.space.example/test"))
    }

    @Test fun sameFilmOnly() {
        assertNull(Cb01MoviePage.replacement(root, root + old, cards("/test-film-2023/")))
        assertNull(Cb01MoviePage.replacement(root, root + old, cards(fresh, "/other/test-film-2024/")))
        assertNull(Cb01MoviePage.replacement(root, root + old, cards(old)))
    }

    @Test fun cardThenWatchUsesRecoveredAddress() = runBlocking {
        val calls = mutableListOf<String>()
        val page = Cb01MoviePage.load(root, old, {
            calls.add(it)
            if (it == root + old) throw failure(404)
            cards()
        }, { assertEquals("test film 2024", it); cards(fresh, fresh) })
        Cb01MoviePage.load(root, page.first, { calls.add(it); cards() }, { error("unexpected search") })
        assertEquals(listOf(root + old, root + fresh, root + fresh), calls)
    }

    @Test fun boundedRetryAndOtherErrors() = runBlocking {
        for (code in listOf(404, 500)) {
            var attempts = 0
            try {
                Cb01MoviePage.load(root, old, { attempts++; throw failure(code) }, { cards(fresh) })
                fail("expected HTTP error")
            } catch (e: HttpException) {
                assertEquals(code, e.code())
            }
            assertEquals(if (code == 404) 2 else 1, attempts)
        }
    }
}

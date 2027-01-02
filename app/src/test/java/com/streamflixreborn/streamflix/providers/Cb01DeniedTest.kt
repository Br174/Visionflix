package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Movie
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.HttpException

class Cb01DeniedTest {
    private fun failure(code: Int): HttpException {
        val raw = okhttp3.Response.Builder().code(code).message("Test")
            .protocol(Protocol.HTTP_1_1).request(Request.Builder()
                .url("https://response.example/private?token=secret").build()).build()
        return HttpException(retrofit2.Response.error<String>("private body".toResponseBody(), raw))
    }

    private fun denied(stage: Cb01Denied.Stage, saved: Movie? = null): Cb01Denied = runBlocking {
        var calls = 0
        try {
            Cb01Denied.check<Unit>("film", saved, { stage }) { calls++; throw failure(403) }
            error("missing error")
        } catch (e: Cb01Denied) {
            assertEquals(1, calls)
            e
        }
    }

    @Test fun stageAndHostWithoutSecrets() {
        for (stage in Cb01Denied.Stage.values()) {
            val report = denied(stage).report("peopleTvFragment")
            assertTrue(report.contains(stage.label))
            assertTrue(report.contains("response.example"))
            assertTrue(report.contains("Filmografia"))
            for (term in listOf("private", "secret", "token", "https://")) assertFalse(report.contains(term))
        }
    }

    @Test fun onlyExactSavedMovie() {
        val movie = Movie(id = "film", title = "Titolo")
        val e = denied(Cb01Denied.Stage.PAGE, movie)
        assertSame(movie, e.saved)
        assertTrue(e.report("favorites").contains("Preferiti"))
        assertNull(denied(Cb01Denied.Stage.PAGE, Movie(id = "other", title = "Altro")).saved)
        assertNull(denied(Cb01Denied.Stage.PAGE, Movie(id = "film")).saved)
    }

    @Test fun non403Unchanged() = runBlocking {
        val original = failure(404)
        try {
            Cb01Denied.check<Unit>("film", null, { Cb01Denied.Stage.PAGE }) { throw original }
            fail("expected HTTP error")
        } catch (e: HttpException) { assertSame(original, e) }
    }

    @Test fun successUnchanged() = runBlocking {
        assertEquals("ok", Cb01Denied.check("film", null, { Cb01Denied.Stage.PAGE }) { "ok" })
    }
}

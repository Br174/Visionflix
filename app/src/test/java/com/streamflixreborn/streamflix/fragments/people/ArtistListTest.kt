package com.streamflixreborn.streamflix.fragments.people

import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class ArtistListTest {
    private fun movie(id: String, year: Int?) = Movie(id = id, title = id).apply {
        released = year?.let { Calendar.getInstance().apply { set(Calendar.YEAR, it) } }
    }
    @Test fun chronologicalWithMissingDateLast() {
        val a = movie("a", 1970)
        val b = movie("b", 2024)
        val c = movie("c", null)
        val items = listOf(c, a, b)
        assertEquals(listOf(a,b,c), ArtistList.select(items, emptyMap(), ArtistRole.ALL, ArtistSort.OLD))
        assertEquals(listOf(b,a,c), ArtistList.select(items, emptyMap(), ArtistRole.ALL, ArtistSort.NEW))
    }

    @Test fun rolesMergeAndMediaStaySeparate() {
        val a = movie("1", 2000)
        val b = TvShow(id="1", title="Serie")
        val merged = ArtistCredit(ArtistList.cast("Persona")).merge(ArtistCredit(setOf(ArtistRole.DIRECT)))
        val map = mapOf(a.artistKey() to merged)
        for (role in listOf(ArtistRole.ACT, ArtistRole.DIRECT))
            assertEquals(listOf(a), ArtistList.select(listOf(a,a,b),map,role,ArtistSort.NAME))
        assertEquals(2, ArtistList.select(listOf(a,b,a),map,ArtistRole.ALL,ArtistSort.NAME).size)
    }

    @Test fun explicitJobsAndPerformancesOnly() {
        assertNull(ArtistList.job("Assistant Director", false))
        assertEquals(ArtistRole.WRITE, ArtistList.job("Screenplay", false))
        assertEquals(ArtistRole.PRODUCE, ArtistList.job("Executive Producer", false))
        assertEquals(ArtistRole.DIRECT, ArtistList.job("Director", false))
        assertTrue(ArtistRole.VOICE in ArtistList.cast("Leo (voice)"))
        assertTrue(ArtistRole.CAMEO in ArtistList.cast("Self (cameo)"))
        assertFalse(ArtistRole.CAMEO in ArtistList.cast("Waiter"))
    }

    @Test fun highlightsAndSort() {
        val titles = (1..15).map { movie(it.toString(), 2000).apply { rating = 10.0 - it / 2.0 } }
        val stats = titles.associate { it.artistKey() to ArtistCredit(popularity = it.id.toDouble()) }
        assertEquals(10, ArtistList.featured(titles + titles, stats).size)
        assertEquals("15", (ArtistList.select(titles,stats,ArtistRole.ALL,ArtistSort.POPULAR).first() as Movie).id)
        assertEquals("1", (ArtistList.select(titles,stats,ArtistRole.ALL,ArtistSort.BEST).first() as Movie).id)
    }
}

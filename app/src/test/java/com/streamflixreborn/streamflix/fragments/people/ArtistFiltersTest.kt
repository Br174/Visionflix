package com.streamflixreborn.streamflix.fragments.people

import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.TvShow
import org.junit.Assert.*
import org.junit.Test

class ArtistFiltersTest {
    @Test fun noBillingGuess() {
        assertFalse(ArtistRole.SUPPORT in ArtistList.cast("John"))
        assertFalse(ArtistRole.SUPPORT in ArtistList.cast("Special appearance"))
        assertTrue(ArtistRole.SUPPORT in ArtistList.cast("John (supporting role)"))
        assertTrue(ArtistRole.SUPPORT in ArtistList.cast("Comparsa"))
    }
    @Test fun filmOnlyAndCombined() {
        val m = Movie(id="1", title="Film")
        val t = TvShow(id="1",title="Serie")
        val c = ArtistCredit(ArtistList.cast("Cameo"),genres=setOf(16),tmdb=1)
        val credits = mapOf("m:1" to c, "s:1" to c)
        val items = listOf(m,t)
        assertEquals(listOf(m), ArtistList.select(items,credits,ArtistRole.SUPPORT,ArtistSort.IMPORTANT))
        assertEquals(listOf(t), ArtistList.select(items,credits,ArtistRole.ACT,ArtistSort.AWARDS,
            ArtistKind.ANIMATION,FilmFacts(awards=setOf("s1"))))
        assertTrue(ArtistList.select(items,credits,ArtistRole.ALL,ArtistSort.NEW,ArtistKind.FOREIGN).isEmpty())
    }
}

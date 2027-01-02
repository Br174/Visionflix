package com.streamflixreborn.streamflix.fragments.search

import org.junit.Assert.*
import org.junit.Test

class SearchControlsTest {
    private val source = listOf("Luna","Sole","Salina","Salerno","Sapori di sale","Sale","Luna")

    @Test fun noVocabularyNoScoring() {
        assertSame(source, TitleQuery.order(source, "sale", false) { _, _ -> error("unexpected scoring") })
    }

    @Test fun vocabularyKeepsEveryHitIncludingDuplicates() {
        val result = TitleQuery.order(source, "sale", true) { rank, name -> rank.score(name) }
        assertEquals(listOf("Sale","Sapori di sale","Salerno","Salina","Sole","Luna","Luna"),result)
    }

    @Test fun optionalFiltersAndVocabularyAreIndependent() {
        for (filters in listOf(false,true)) for (enabled in listOf(false,true)) {
            val candidates = if (filters) source.filterNot { it == "Sole" } else source
            val result = TitleQuery.order(candidates, "sale",
                TitleQuery.useVocabulary(enabled, "sale", false)) { r, t -> r.score(t) }
            assertEquals(!filters, "Sole" in result)
            assertEquals(if (enabled) "Sale" else "Luna", result.first())
            assertEquals(candidates.sorted(), result.sorted())
        }
    }

    @Test fun explicitSortAndEmptyQueryStayInOrder() {
        assertFalse(TitleQuery.useVocabulary(true, "sale", true))
        assertFalse(TitleQuery.useVocabulary(true, " ", false))
    }
}

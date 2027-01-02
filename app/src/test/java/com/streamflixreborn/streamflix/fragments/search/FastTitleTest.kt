package com.streamflixreborn.streamflix.fragments.search

import org.junit.Assert.assertEquals
import org.junit.Test

class FastTitleTest {
    private val rank = TitleQuery.Ranker("sale")
    @Test fun order() {
        assertEquals(listOf(0,1,1,1,2,3,4,4,5),
            listOf("Sale","Sapori di sale","Sale fino","Domani SALE!","Salerno",
                "Le saline","Le scale","Sole","Luna").map { rank.score(it) })
    }
    @Test fun metadata() {
        assertEquals(3, rank.score("Il mare", "Una storia di salsedine"))
        assertEquals(1, TitleQuery.Ranker("caffe latte").score("Un caffè-latte"))
        assertEquals(5, TitleQuery.Ranker("").score("Film"))
    }
    @Test fun localRanking() {
        val titles = List(5000) { if (it % 5 == 0) "Sale fino" else "Film numero $it" }
        val start = System.nanoTime()
        assertEquals(1000, titles.count { rank.score(it) < 5 })
        println("FastTitleTest 5000 titles ms=" + (System.nanoTime() - start) / 1000000)
    }
}

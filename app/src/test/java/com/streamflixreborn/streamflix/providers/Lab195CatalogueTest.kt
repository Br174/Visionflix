package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.fragments.search.Lab170NativePagingPolicy
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.*
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class Lab195CatalogueTest {
    private val source = "https://catalog.example"
    @Test fun newCardsKeepYearTitleAndKind() {
        val doc = Jsoup.parse("""<a href="/abc.html" data-kind="movie" data-title="Film" data-year="1982"
            data-category="Crime / Commedia"><img src="/a.jpg"></a>
            <a href="/serie.html" data-kind="tv" data-title="Serie"></a>
            <a href="https://other.example/x" data-kind="movie" data-title="Other"></a>""")
        assertTrue(Lab193EndpointPolicy.hasAltadefinizioneCards(doc))
        val card = Lab195Catalogue.read(doc,source,false).single()
        assertEquals("/abc.html", card.path)
        assertEquals("1982-01-01",card.date)
        assertEquals(listOf("Crime","Commedia"),card.genres)
        assertEquals("Serie", Lab195Catalogue.read(doc,source,true).single().title)
    }

    @Test fun completeArchiveIncludingLastPartialPage() = runBlocking {
        var index = 0
        val ids = hashSetOf<String>()
        while (true) {
            val batch = Lab195Catalogue.next<Int>(index, ids, { it.toString() }, { it }) { n ->
                ((n-1)*30+1..minOf(n*30,30339)).toList()
            }
            index = batch.page
            for (id in batch.additions) assertTrue(ids.add(id.toString()))
            if (!batch.more) break
        }
        assertEquals(30339,ids.size)
        assertTrue("30339" in ids)
        assertTrue(index > 1000)
    }

    @Test fun duplicateAndFilteredPageAreNotEndOfArchive() = runBlocking {
        val batch = Lab195Catalogue.next<Int>(239,setOf("1"),{it.toString()},{ it.filter { n -> n!=2 } }) {
            when(it) {240 -> listOf(1); 241 -> listOf(2); 242 -> emptyList(); else -> listOf(3,3)}
        }
        assertEquals(243,batch.page)
        assertEquals(listOf(3),batch.additions)
    }

    @Test fun repeatedPageStops() = runBlocking {
        val batch = Lab195Catalogue.next<Int>(1,setOf("1"),{it.toString()},{it}) { listOf(1) }
        assertFalse(batch.more)
        assertEquals(4,batch.page)
    }

    @Test fun roomRequestsStaySmall() = runBlocking {
        val keys = (1..30339).map { it.toString() }
        val rows = Lab195Catalogue.rows(keys) { assertTrue(it.size <= 800); flowOf(it) }.first()
        assertEquals(keys,rows)
    }

    @Test fun publicPageLinksForFilmAndSeries() {
        assertEquals("$source/peliculas",Lab195Catalogue.queryPage("$source/", "peliculas",1))
        assertEquals("$source/series?page=2",Lab195Catalogue.queryPage(source, "/series/",2))
        assertEquals("$source/peliculas?page=241",Lab195Catalogue.queryPage(source,"peliculas",241))
    }

    @Test fun noEarlyCutoff() {
        assertTrue(Lab170NativePagingPolicy.shouldContinue(1012,0,0))
        assertFalse(Lab170NativePagingPolicy.shouldContinue(1012,3,0))
    }
}

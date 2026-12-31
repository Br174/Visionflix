package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import com.streamflixreborn.streamflix.models.Movie

class CbUnoFiltersTest {
    private val root = "https://a.example"
    @Test fun optionsUseOnlyActiveProviderAndExcludeQuality() {
        val doc = Jsoup.parse("""<select><option>Film HD Streaming</option><option value="/azione/">Azione</option></select>
            <select><option>Film per Paese</option><option value="/usa/">USA</option><option value="https://other.example/it/">Italia</option></select>
            <select><option>Film per Anno</option><option value="/years/2017/">2017</option></select>
            <select><option>Definizioni</option><option value="/4k/">4K</option></select>""",root)
        val menu = CbUnoFilters.routes(doc,root)
        assertEquals(3,menu.size)
        assertEquals("$root/usa/",menu["country" to CbUnoFilters.key("Stati Uniti")]?.url)
        assertEquals("$root/azione/page/2/", CbUnoFilters.page(menu.getValue("genre" to "azione").url,2))
        val f = AdvancedSearchFilters(year=2017, type=AdvancedSearchFilters.ContentType.MOVIE)
        val route = CbUnoFilters.select(menu,f)
        assertEquals("$root/years/2017/",route?.url)
        assertEquals(f.copy(year=null),CbUnoFilters.remaining(f,route))
        assertEquals(f,CbUnoFilters.remaining(f,null))
    }

    @Test fun combinedCriteriaAndMissingYear() {
        val country = AdvancedSearchFilters.CountryFilter.entries.first { it != AdvancedSearchFilters.CountryFilter.ALL }
        val genre = AdvancedSearchFilters.GenreFilter.entries.first { it != AdvancedSearchFilters.GenreFilter.ALL }
        val f = AdvancedSearchFilters(year=2025, country=country, genre=genre)
        val menu = mapOf(("genre" to CbUnoFilters.key(genre.label)) to CbUnoFilters.Route("genre","$root/g/"))
        val rest = CbUnoFilters.remaining(f,CbUnoFilters.select(menu,f))
        assertEquals(f.year,rest.year)
        assertEquals(country,rest.country)
        assertTrue(rest.effectiveGenres.isEmpty())
    }

    @Test fun readsLocalGenres() {
        val doc = Jsoup.parse("""<article><h3><a href="/abc.html">Prova (2025)</a></h3>Film/Azione/Commedia – DURATA 90 min</article>""",root)
        val movie = CbUnoFilters.cards(doc,false).single() as Movie
        assertEquals(listOf("Azione","Commedia"),movie.genres.map { it.name })
    }
}

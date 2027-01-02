package com.streamflixreborn.streamflix.providers

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchAddressPolicyTest {
    private val source = "https://cinema.example"
    private val verified = "https://nuovo.example"
    private fun choose(target: String?, start: String = source) =
        SearchAddressPolicy.choose(start, target, setOf(verified))

    @Test fun canonicalRoot() {
        assertEquals("https://www.cinema.example", choose("https://www.cinema.example"))
        assertEquals(source, choose(source, "http://cinema.example"))
    }
    @Test fun sameEngineVerifiedAddress() = assertEquals(verified, choose(verified))
    @Test fun unrelatedSourcesAreRejected() {
        for (target in listOf(null, "https://other.example", "https://cinema.example.invalid",
            "http://cinema.example", "https://cinema.example@other.example", "https://cinema.example:8090",
            "https://cinema.example/login", "https://cinema.example?x=1"))
            assertEquals(source, choose(target))
    }
    @Test fun preserveSeriesPath() {
        val series = "$source/serie"
        assertEquals(series, choose(verified, series))
    }
}

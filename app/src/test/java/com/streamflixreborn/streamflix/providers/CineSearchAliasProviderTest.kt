package com.streamflixreborn.streamflix.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CineSearchProviderCatalogTest {
    @Test
    fun exactlyTwentyDistinctCineSearchProvidersAreRegistered() {
        val providers = Provider.providers.keys.filter { it.name.startsWith("CineSearch ·") }
        assertEquals(20, providers.size)
        assertEquals(20, providers.map { it.name }.toSet().size)
        assertEquals(20, providers.map { it.baseUrl.trimEnd('/') }.toSet().size)
    }

    @Test
    fun requestedItalianSitesHaveIndependentNativeEngines() {
        val names = CineSearchProviderCatalog.providers.map { it.engineId }
        listOf(
            "CB01", "CBUno", "Altadefinizione", "Altadefinizione01",
            "Eurostreaming", "GuardaSerie", "GuardaFlix", "Filmez", "ToonItalia"
        ).forEach { expected ->
            assertTrue(expected + " must be present", expected in names)
        }
        assertFalse(CineSearchProviderCatalog.providers.any { it.javaClass.simpleName.contains("Alias") })
    }
}

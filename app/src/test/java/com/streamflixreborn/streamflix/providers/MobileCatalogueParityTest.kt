package com.streamflixreborn.streamflix.providers

import org.junit.Assert.*
import org.junit.Test

class MobileCatalogueParityTest {
    @Test fun phoneAndTvExposeSameModeAndVariants() {
        for (layout in listOf("mobile","tv")) {
            val enabled = TvProviderProfile.supportsLayout(layout)
            assertTrue(enabled)
            val mode = TvEngineGroupPolicy.mode(enabled, "CINESEARCH")
            assertEquals(TvEngineGroupPolicy.Mode.CINESEARCH, mode)
            for (provider in listOf("CB01", "CBUno", "AltadefinizioneALT", "Altadefinizione01", "GuardaFlix", "StreamingCommunity", "Eurostreaming", "TMDb (it)")) {
                assertTrue(provider, TvEngineGroupPolicy.active(mode, provider, "it", false))
            }
            val original = TvEngineGroupPolicy.mode(enabled,null)
            assertFalse(TvEngineGroupPolicy.active(original,"CBUno","it",false))
            assertTrue(TvEngineGroupPolicy.active(original,"CB01","it",false))
            assertNotEquals(TvEngineGroupPolicy.registrySuffix(mode),TvEngineGroupPolicy.registrySuffix(original))
        }
    }

    @Test fun selectorsDoNotMergeCineblogEndpoints() {
        val feed = """{"providers":{"CB01":{"baseUrl":"https://first.example"},"CBUno":{"baseUrl":"https://second.example"}}}"""
        val entries = TvEngineGroupPolicy.parseFeed(feed)
        assertEquals(setOf("CB01","CBUno"),entries.map { it.engine }.toSet())
        assertEquals(2,entries.map { it.url }.distinct().size)
    }
}

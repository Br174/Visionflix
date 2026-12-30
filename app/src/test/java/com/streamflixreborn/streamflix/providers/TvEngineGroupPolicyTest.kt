package com.streamflixreborn.streamflix.providers

import org.junit.Assert.*
import org.junit.Test

class TvEngineGroupPolicyTest {
    @Test fun defaultsMobileAndDownloaderPolicyRemainOriginal() {
        assertEquals(TvEngineGroupPolicy.Mode.ORIGINAL, TvEngineGroupPolicy.mode(true, null))
        assertEquals(TvEngineGroupPolicy.Mode.ORIGINAL, TvEngineGroupPolicy.mode(false, "CINESEARCH"))
        assertEquals(TvEngineGroupPolicy.Mode.ORIGINAL, TvEngineGroupPolicy.mode(true, "unknown"))
    }
    @Test fun cineGroupIncludesExplicitNativeLanguagesPlutoAndKeepsItalianLive() {
        val mode = TvEngineGroupPolicy.Mode.CINESEARCH
        assertTrue(TvEngineGroupPolicy.active(mode,"CBUno","it",false))
        assertTrue(TvEngineGroupPolicy.active(mode,"AltadefinizioneALT","it",false))
        assertTrue(TvEngineGroupPolicy.active(mode,"CB01","it",false))
        assertTrue(TvEngineGroupPolicy.active(mode,"Pluto TV","it",true))
        assertFalse(TvEngineGroupPolicy.active(mode,"CB01","en",false))
        assertFalse(TvEngineGroupPolicy.active(mode,"FrenchAnime","fr",false))
        assertFalse(TvEngineGroupPolicy.active(mode,"Unverified","it",false))
        assertFalse(TvEngineGroupPolicy.active(TvEngineGroupPolicy.Mode.ORIGINAL,"CBUno","it",false))
        assertEquals("Eurostreaming",TvEngineGroupPolicy.engineForFeed("Eurostreaming"))
        assertEquals("CBUno",TvEngineGroupPolicy.engineForFeed("CBUno"))
        assertEquals("Frembed",TvEngineGroupPolicy.engineForFeed("FrembedS6"))
    }
    @Test fun cineFeedKeepsTwentyEntriesButActivatesOnlyItalianEngines() {
        val expected = linkedMapOf(
            "CB01" to "it", "StreamingCommunity" to "it", "GuardaSerie" to "it",
            "CBUno" to "it", "AltadefinizioneALT" to "it", "Altadefinizione01" to "it",
            "Eurostreaming" to "it", "AnimeWorld" to "it", "AnimeUnity" to "it",
            "AnimeSaturn" to "it", "GuardaFlix" to "it", "Filmez" to "it", "AnimeAV1" to "es",
            "Anime Online Ninja" to "es", "FrenchAnime" to "fr", "FrenchManga" to "fr",
            "AniWorld" to "de", "Anikoto" to "en", "ToonItalia" to "it", "Frembed" to "fr"
        )
        val cine = TvEngineGroupPolicy.Mode.CINESEARCH
        assertEquals(expected.keys, TvEngineGroupPolicy.catalogueNames())
        assertEquals(13, expected.count { (name, language) -> TvEngineGroupPolicy.active(cine, name, language, false) })
        assertTrue(TvEngineGroupPolicy.active(cine, "Filmez", "it", false))
        assertFalse(TvEngineGroupPolicy.active(cine, "FrenchAnime", "it", false))
        assertEquals("Anime Online Ninja", TvEngineGroupPolicy.engineForFeed("AnimeNinja"))
        assertEquals("Anikoto", TvEngineGroupPolicy.engineForFeed("AniKoto"))
        assertEquals("Frembed", TvEngineGroupPolicy.engineForFeed("FrembedS6"))
        assertEquals("fr", TvEngineGroupPolicy.feedLanguage("Frembed"))
        assertEquals("es", TvEngineGroupPolicy.feedLanguage("Anime Online Ninja"))
        assertEquals("it", TvEngineGroupPolicy.feedLanguage("Eurostreaming"))
        assertEquals("it", TvEngineGroupPolicy.feedLanguage("Filmez"))
    }
    @Test fun feedMapsOnlyExplicitCompatibleKeys() {
        val entries=TvEngineGroupPolicy.parseFeed("""{"providers":{"CB01":{"baseUrl":"https://one.example.org"},"CBUno":{"baseUrl":"https://two.example.org"},"AltadefinizioneALT":{"baseUrl":"https://three.example.org"},"FrenchAnime":{"baseUrl":"https://foreign.example.org"},"GuardaSerie":{"baseUrl":"file:///etc/passwd"},"AnimeWorld":{"baseUrl":"https://127.0.0.1"},"AnimeUnity":{"baseUrl":"https://user:pass@example.org"}}}""")
        assertEquals(listOf("CB01","CBUno","AltadefinizioneALT","FrenchAnime"),entries.map{it.engine})
        assertEquals("https://two.example.org",entries[1].url)
    }
    @Test fun cacheScopesDoNotOverlapAndVariantCannotBeInvented() {
        val original=TvEngineGroupPolicy.registrySuffix(TvEngineGroupPolicy.Mode.ORIGINAL)
        val cine=TvEngineGroupPolicy.registrySuffix(TvEngineGroupPolicy.Mode.CINESEARCH)
        assertNotEquals(original,cine)
        assertEquals("",original)
        assertTrue(TvEngineGroupPolicy.isVariant("AltadefinizioneALT"))
        assertFalse(TvEngineGroupPolicy.isVariant("Altadefinizione01"))
    }
    @Test fun duplicateEndpointDiagnosticsDistinguishSameAddressFromDistinctEngines() {
        val duplicates = TvEngineGroupPolicy.duplicateEndpointGroups(
            listOf(
                TvEngineGroupPolicy.Endpoint("CB01", "https://same.example/", null),
                TvEngineGroupPolicy.Endpoint("CBUno", "https://same.example", null),
                TvEngineGroupPolicy.Endpoint("Filmez", "https://other.example", null),
            )
        )
        assertEquals(listOf("CB01", "CBUno"), duplicates["https://same.example"])
        assertFalse(duplicates.containsKey("https://other.example"))
    }

    @Test fun feedRejectsMalformedAndNonStringEntries() {
        assertTrue(TvEngineGroupPolicy.parseFeed("""{"providers":{"CB01":{"baseUrl":123},"CBUno":true,"AnimeWorld":{"baseUrl":"https://valid.example.org/a"}}}""").isEmpty())
    }
}

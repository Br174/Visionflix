package com.streamflixreborn.streamflix.providers

import org.junit.Assert.*
import org.junit.Test

class TvEngineGroupPolicyTest {
    @Test fun defaultsAndMobileAreOriginal() {
        assertEquals(TvEngineGroupPolicy.Mode.ORIGINAL, TvEngineGroupPolicy.mode(true, null))
        assertEquals(TvEngineGroupPolicy.Mode.ORIGINAL, TvEngineGroupPolicy.mode(false, "CINESEARCH"))
        assertEquals(TvEngineGroupPolicy.Mode.ORIGINAL, TvEngineGroupPolicy.mode(true, "unknown"))
    }
    @Test fun cineGroupIncludesIndependentItalianVariantsAndKeepsItalianLive() {
        val mode = TvEngineGroupPolicy.Mode.CINESEARCH
        assertTrue(TvEngineGroupPolicy.active(mode,"CBUno","it",false))
        assertTrue(TvEngineGroupPolicy.active(mode,"AltadefinizioneALT","it",false))
        assertTrue(TvEngineGroupPolicy.active(mode,"CB01","it",false))
        assertTrue(TvEngineGroupPolicy.active(mode,"Pluto TV","it",true))
        assertFalse(TvEngineGroupPolicy.active(mode,"CB01","en",false))
        assertFalse(TvEngineGroupPolicy.active(mode,"FrenchAnime","fr",false))
        assertFalse(TvEngineGroupPolicy.active(mode,"Unverified","it",false))
        assertFalse(TvEngineGroupPolicy.active(TvEngineGroupPolicy.Mode.ORIGINAL,"CBUno","it",false))
        assertEquals("Eurostreaming Serie",TvEngineGroupPolicy.engineForFeed("Eurostreaming"))
        assertEquals("CBUno",TvEngineGroupPolicy.engineForFeed("CBUno"))
        assertEquals("FrembedS6",TvEngineGroupPolicy.engineForFeed("FrembedS6"))
    }
    @Test fun feedMapsOnlyExplicitItalianCompatibleKeys() {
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
    @Test fun feedRejectsMalformedAndNonStringEntries() {
        assertTrue(TvEngineGroupPolicy.parseFeed("""{"providers":{"CB01":{"baseUrl":123},"CBUno":true,"AnimeWorld":{"baseUrl":"https://valid.example.org/a"}}}""").isEmpty())
    }
}

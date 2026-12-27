package com.streamflixreborn.streamflix.fragments.search

import com.streamflixreborn.streamflix.utils.Lab186AudioEvidencePolicy.Evidence
import org.junit.Assert.*
import org.junit.Test

class StrictItalianSearchPolicyTest {
    @Test fun permitsVerifiedItalian() {
        assertTrue(StrictItalianSearchPolicy.permitsOnDemand(Evidence.ITALIAN, false))
    }
    @Test fun rejectsUnknownAndForeign() {
        assertFalse(StrictItalianSearchPolicy.permitsOnDemand(Evidence.UNKNOWN, false))
        assertFalse(StrictItalianSearchPolicy.permitsOnDemand(Evidence.FOREIGN, false))
    }
    @Test fun subtitleOnlyIsNotDubbed() {
        assertFalse(StrictItalianSearchPolicy.permitsOnDemand(Evidence.ITALIAN, true))
    }
    @Test fun originalCatalogueEvidenceDoesNotFollowTransientSelection() {
        assertEquals("", StrictItalianSearchPolicy.evidenceEndpoint(true, null, "https://example.test/other"))
        assertEquals("https://example.test/catalogue", StrictItalianSearchPolicy.evidenceEndpoint(true, "https://example.test/catalogue", "https://example.test/other"))
        assertEquals("https://example.test/local", StrictItalianSearchPolicy.evidenceEndpoint(false, null, "https://example.test/local"))
    }
    @Test fun initialUserFilterIsVerifiedItalian() {
        assertEquals(com.streamflixreborn.streamflix.providers.AdvancedSearchFilters.ItalianFilter.YES,
            SavedSearchFilterState().italian)
    }

    @Test fun italianSourceAcceptsUnknownButNotKnownForeignOrForeignSource() {
        assertTrue(StrictItalianSearchPolicy.italianCatalogue("it"))
        assertTrue(StrictItalianSearchPolicy.italianCatalogue("it-IT"))
        assertFalse(StrictItalianSearchPolicy.italianCatalogue("en"))
        assertFalse(StrictItalianSearchPolicy.italianCatalogue(null))
        assertTrue(StrictItalianSearchPolicy.permitsItalianCatalogue(true, Evidence.UNKNOWN))
        assertTrue(StrictItalianSearchPolicy.permitsItalianCatalogue(true, Evidence.ITALIAN))
        assertFalse(StrictItalianSearchPolicy.permitsItalianCatalogue(true, Evidence.FOREIGN))
        for (evidence in Evidence.entries)
            assertFalse(StrictItalianSearchPolicy.permitsItalianCatalogue(false, evidence))
    }


    @Test fun italianMetadataVisibilityDoesNotClaimConfirmedAudio() {
        assertTrue(StrictItalianSearchPolicy.italianMetadataCatalogue(true, "it", false))
        assertTrue(StrictItalianSearchPolicy.italianMetadataCatalogue(true, "it-IT", false))
        assertFalse(StrictItalianSearchPolicy.italianMetadataCatalogue(true, "it", true))
        assertFalse(StrictItalianSearchPolicy.italianMetadataCatalogue(true, "en", false))
        assertFalse(StrictItalianSearchPolicy.italianMetadataCatalogue(false, "it", false))
    }

    @Test fun italianWatchInfoIsNotAnArbitraryPlaybackEndpoint() {
        val trusted = "https://www.themoviedb.org/movie/123/watch?locale=IT"
        assertEquals(trusted, StrictItalianSearchPolicy.officialItalianWatchPage(trusted))
        assertNull(StrictItalianSearchPolicy.officialItalianWatchPage("https://www.themoviedb.org.evil.test/movie/123/watch"))
        assertNull(StrictItalianSearchPolicy.officialItalianWatchPage("http://www.themoviedb.org/movie/123/watch"))
        assertNull(StrictItalianSearchPolicy.officialItalianWatchPage("https://www.themoviedb.org@evil.test/movie/123/watch"))
        assertNull(StrictItalianSearchPolicy.officialItalianWatchPage(null))
    }
    @Test fun tmdbVirtualItalianIdentityIsLocalMetadataNotPlaybackEvidence() {
        assertTrue(StrictItalianSearchPolicy.localItalianMetadataCatalogue("TMDb (it)", false, false))
        assertTrue(StrictItalianSearchPolicy.localItalianMetadataCatalogue("TMDb (it-IT)", false, false))
        assertFalse(StrictItalianSearchPolicy.localItalianMetadataCatalogue("TMDb (en)", false, false))
        assertFalse(StrictItalianSearchPolicy.localItalianMetadataCatalogue("TMDb (it)", true, false))
        assertFalse(StrictItalianSearchPolicy.localItalianMetadataCatalogue("TMDb (it)", false, true))
        assertFalse(StrictItalianSearchPolicy.localItalianMetadataCatalogue("Unknown (it)", false, false))
    }

    @Test fun originalAudioRequiresExplicitEditionNotLanguageOrSubtitleGuess() {
        assertTrue(StrictItalianSearchPolicy.originalEdition("Film [V.O.]", null))
        assertTrue(StrictItalianSearchPolicy.originalEdition("Film", "Audio originale"))
        assertTrue(StrictItalianSearchPolicy.originalEdition("Film [V.O. SUB ITA]", null))
        assertFalse(StrictItalianSearchPolicy.originalEdition("Film [ENG]", null))
        assertFalse(StrictItalianSearchPolicy.originalEdition("Film [SUB ITA]", null))
        assertFalse(StrictItalianSearchPolicy.originalEdition("Originale", "HD"))
    }

    @Test fun localTmdbGateRetainsFilmAndSeriesPosters() {
        // Exercise the real TV gate independently of the current build flavor.
        // The virtual catalog is absent from ordinary Provider.providers.
        val gate = ItalianMovieGate(null, tvLayout = true)
        val items = listOf(
            com.streamflixreborn.streamflix.models.Movie(id = "111", title = "Natale"),
            com.streamflixreborn.streamflix.models.TvShow(id = "222", title = "Natale")
        )
        for (item in items) {
            for (mode in com.streamflixreborn.streamflix.providers.AdvancedSearchFilters.ItalianFilter.entries) {
                assertTrue(gate.hasVisible(listOf(item), false, "TMDb (it)", mode))
            }
        }
    }
}


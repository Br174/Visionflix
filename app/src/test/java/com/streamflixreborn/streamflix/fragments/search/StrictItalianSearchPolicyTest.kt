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

}

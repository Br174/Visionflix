package com.streamflixreborn.streamflix.utils

import org.junit.Assert.*
import org.junit.Test

class VisionMetadataPolicyTest {
    @Test fun matchesSameIdentifier() {
        assertTrue(VisionMetadataPolicy.sameTitle("tt123", "tt123", "A", "B", null, null))
        assertFalse(VisionMetadataPolicy.sameTitle("tt123", "tt124", "A", "A", 2020, 2020))
    }
    @Test fun sameTitleMustHaveCompatibleYearWithoutId() {
        assertTrue(VisionMetadataPolicy.sameTitle(null, null, "Città!", "Citta", 2020, 2021))
        assertFalse(VisionMetadataPolicy.sameTitle(null, null, "Città", "Citta", null, 2021))
        assertFalse(VisionMetadataPolicy.sameTitle(null, null, "Città", "Citta", 1999, 2021))
        assertFalse(VisionMetadataPolicy.sameTitle(null, null, "Città", "Città 2", 2020, 2020))
    }
}

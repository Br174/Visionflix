package com.streamflixreborn.streamflix.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Lab205TvEndpointPriorityTest {
    @Test fun adoptsVerifiedFeedEndpoint() {
        assertEquals("https://new.example", Lab205TvEndpointPriority.next("https://old.example", true, listOf("https://new.example")))
    }

    @Test fun keepsLastAdoptedIfFeedHasNoEntry() {
        assertEquals("https://old.example", Lab205TvEndpointPriority.next("https://old.example", false, emptyList()))
    }

    @Test fun failedVerificationReturnsToPreservedReserves() {
        assertNull(Lab205TvEndpointPriority.next("https://old.example", true, emptyList()))
    }
}

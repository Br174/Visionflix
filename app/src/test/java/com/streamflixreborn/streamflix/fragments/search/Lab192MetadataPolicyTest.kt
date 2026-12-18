package com.streamflixreborn.streamflix.fragments.search

import com.google.gson.Gson
import com.streamflixreborn.streamflix.utils.TMDb3
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import org.junit.Assert.*
import org.junit.Test

class Lab192MetadataPolicyTest {
    private val policy = Lab192MetadataPolicy
    private fun offers(kind: String, region: String = "IT") = Gson().fromJson(
        """{"results":{"$region":{"link":"x","$kind":[{"provider_id":39}]}}}""",
        TMDb3.WatchProviderResult::class.java
    )

    @Test fun subscriptionWithoutPurchase() {
        assertTrue(policy.matches("FR", listOf("fr"), policy.platformIds("29|39"), offers("flatrate")))
    }
    @Test fun purchaseWithoutSubscription() {
        assertTrue(policy.matches(null, null, setOf(39), offers("buy")))
    }
    @Test fun bothConstraintsAreRequired() {
        assertFalse(policy.matches("IT", listOf("FR"), setOf(39), offers("buy")))
        assertFalse(policy.matches("FR", listOf("FR"), setOf(8), offers("flatrate")))
    }
    @Test fun otherMarketDoesNotProveItalianAvailability() {
        assertFalse(policy.matches(null, null, setOf(39), offers("buy","US")))
    }
    @Test fun unknownCountryIsNotProof() {
        assertFalse(policy.matches("IT", null, null, null))
        assertTrue(policy.matches("IT", listOf("FR","IT"), null, null))
    }
    @Test fun failureIsIsolatedAndOrderIsPreserved() = runBlocking {
        val hits = policy.retainVerified(listOf(42, 500, 3001, 7), Semaphore(2)) {
            if (it == 500) throw java.io.IOException()
            if (it == 42) delay(30)
            it != 7
        }
        assertEquals(listOf(42, 3001), hits)
    }
}

package com.streamflixreborn.streamflix.providers

import kotlinx.coroutines.*
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class Lab193EndpointPolicyTest {
    private val policy = Lab193EndpointPolicy

    @Test fun landingPageIsNotACatalogue() {
        assertFalse(policy.hasAltadefinizioneCards(Jsoup.parse("<html><h1>Welcome</h1></html>")))
        assertFalse(policy.hasAltadefinizioneCards(Jsoup.parse(
            "<div id=dle-content><div class='boxgrid caption'><h3><a href=''>Empty</a></h3></div></div>")))
    }

    @Test fun recognizesProviderCard() {
        assertTrue(policy.hasAltadefinizioneCards(Jsoup.parse(
            "<div id=dle-content><div class='boxgrid caption'><h3><a href='/title'>Film</a></h3></div></div>")))
    }

    @Test fun triesDistinctConfiguredSourcesBeforeHistory() {
        assertEquals(listOf("new", "old", "default"),
            policy.candidates(listOf("new/", "new"), "old", "old/", "default"))
    }

    @Test fun failedAddressDoesNotHideWorkingReplacement() = runBlocking {
        val attempts = mutableListOf<String>()
        val chosen = policy.firstWorking(listOf("dead", "empty", "new", "old")) {
            attempts.add(it)
            when (it) {
                "dead" -> throw java.io.IOException()
                "empty" -> null
                else -> it
            }
        }
        assertEquals("new", chosen)
        assertEquals(listOf("dead", "empty", "new"), attempts)
    }

    @Test fun noVerifiedUrlDoesNotClearManual() = runBlocking {
        val chosen = policy.firstWorking(listOf("offline")) { null }
        assertNull(chosen)
        assertFalse(policy.canRestore(chosen, "saved", "saved", null, null))
    }

    @Test fun respectsChangesDuringRefresh() {
        assertFalse(policy.canRestore("new", "a", "b", null, null))
        assertFalse(policy.canRestore("new", null, null, "a", "b"))
        assertTrue(policy.canRestore("new", "a", "a", null, null))
    }

    @Test fun preservesCancellation() {
        try {
            runBlocking { policy.firstWorking(listOf("a")) { throw CancellationException("stop") } }
            fail("Cancellation ignored")
        } catch (_: CancellationException) {}
    }
}

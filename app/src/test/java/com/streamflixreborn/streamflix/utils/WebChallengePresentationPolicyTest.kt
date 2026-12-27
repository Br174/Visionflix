package com.streamflixreborn.streamflix.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebChallengePresentationPolicyTest {
    @Test fun fastVerificationDoesNotOpenWindow() {
        assertFalse(WebChallengePresentationPolicy.shouldPresent(true, 1000, 1000))
        assertFalse(WebChallengePresentationPolicy.shouldPresent(true, 1000, 6999))
        assertFalse(WebChallengePresentationPolicy.shouldPresent(false, 1000, 7000))
    }

    @Test fun persistentVerificationRemainsVisibleToUser() {
        assertTrue(WebChallengePresentationPolicy.shouldPresent(true, 1000, 7000))
    }

    @Test fun noChallengeOrMissingObservationDoesNotShow() {
        assertFalse(WebChallengePresentationPolicy.shouldPresent(false, 0, 100_000))
        assertFalse(WebChallengePresentationPolicy.shouldPresent(true, null, 100_000))
        assertFalse(WebChallengePresentationPolicy.shouldPresent(true, 7000, 1000))
    }
}

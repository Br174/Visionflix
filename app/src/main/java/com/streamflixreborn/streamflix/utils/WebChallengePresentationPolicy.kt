package com.streamflixreborn.streamflix.utils

/** UI timing only. Never performs or approves verification. */
internal object WebChallengePresentationPolicy {
    private const val PERSISTENCE_MS = 6_000L

    fun shouldPresent(isChallenge: Boolean, firstObservedMs: Long?, nowMs: Long): Boolean =
        isChallenge && firstObservedMs != null &&
            nowMs >= firstObservedMs && nowMs - firstObservedMs >= PERSISTENCE_MS
}

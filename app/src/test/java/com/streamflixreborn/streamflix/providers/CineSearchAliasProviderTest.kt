package com.streamflixreborn.streamflix.providers

import org.junit.Assert.assertEquals
import org.junit.Test

class CineSearchAliasProviderTest {
    @Test
    fun exactlyNineteenCineSearchProvidersAreRegistered() {
        val count = Provider.providers.keys.count { it.name.startsWith("CineSearch ·") }
        assertEquals(19, count)
    }
}

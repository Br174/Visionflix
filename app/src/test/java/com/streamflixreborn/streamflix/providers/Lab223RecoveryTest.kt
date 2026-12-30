package com.streamflixreborn.streamflix.providers

import com.streamflixreborn.streamflix.models.Video
import org.junit.Assert.*
import org.junit.Test

class Lab223RecoveryTest {
    @Test fun failedReaderKeepsSiblingThenNextProvider() {
        val a = Video.Server("visionflix-fallback://first/0","first 1")
        val b = Video.Server("visionflix-fallback://first/1","first 2")
        val c = Video.Server("visionflix-fallback://second/0","second 1")
        val items = Lab202Scope.allowed(listOf(a,a,b,c),true)
        assertEquals(listOf(a,b,c),items)
        assertTrue(Lab202Scope.allowed(items,false).isEmpty())
        assertEquals(b,Lab200Sources.next(items,a,setOf(a)))
        assertEquals(c,Lab200Sources.next(items,b,setOf(a,b)))
        assertNull(Lab200Sources.next(items,c,setOf(a,b,c)))
    }
}

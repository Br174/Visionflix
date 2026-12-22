package com.streamflixreborn.streamflix.providers

import org.junit.Test
import org.junit.Assert.*

class Lab211WebTest {
    private val base="https://toonitalia.space"
    private val page="$base/prova/"
    @Test fun episodePage() { assertEquals(page,Lab211Web.original(page+"#s2e3",base)) }
    @Test fun rejectUnrelatedPages() {
        for(link in listOf("https://toonitalia.space.example.com/a","https://x@toonitalia.space/a","http://toonitalia.space/a","file:///tmp",base))
            assertNull(Lab211Web.original(link,base))
    }
    @Test fun navigation() {
        assertTrue(Lab211Web.allowed(page,page))
        assertTrue(Lab211Web.allowed("https://uprot.net/msf/example",page))
        assertFalse(Lab211Web.allowed("$base/other/",page))
        assertFalse(Lab211Web.allowed(page,null))
    }
    @Test fun status() {
        assertEquals(4,listOf("empty","media","page",null).map { Lab211Web.message(it) }.distinct().size)
    }
}

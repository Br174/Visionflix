package com.streamflixreborn.streamflix.providers

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class Lab206LiveTest {
    @Test fun recognizesLiveOnly() {
        val raw="""{"specVersion":2,"types":["live"],"resources":["catalog"]}"""
        assertTrue(Lab206Live.live(Json.parseToJsonElement(raw).jsonObject))
        assertFalse(Lab206Live.live(Json.parseToJsonElement(raw.replace("live","video")).jsonObject))
    }
    @Test fun sameOrigin() {
        val base="https://example.org/".toHttpUrl()
        assertEquals("https://example.org/live/",Lab206Live.child(base,"live").toString())
        assertNull(Lab206Live.child(base,"//elsewhere.org"))
        assertNull(Lab206Live.child(base,"http://example.org"))
    }
    @Test fun responseFormats() {
        val url="https://example.org/tv.m3u8"
        val row="""{"name":"TV","url":"$url"}"""
        for(raw in listOf(row,"[$row]","""{"data":$row}""","""{"result":$row}"""))
            assertEquals("TV" to url,Lab206Live.resolved(raw))
        assertNull(Lab206Live.resolved("[]"))
        assertNull(Lab206Live.resolved("""{"url":"file:///local"}"""))
    }
    @Test fun cursorFromService() {
        assertEquals(listOf(47),Lab206Live.page<Int>(2){ listOf(it ?: 0) to 47 })
        assertTrue(Lab206Live.page<Int>(3){ listOf(1) to 47 }.isEmpty())
        assertTrue(Lab206Live.page<Int>(2){ listOf(1) to null }.isEmpty())
    }
}

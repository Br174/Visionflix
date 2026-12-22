package com.streamflixreborn.streamflix.providers

import org.junit.Test
import org.junit.Assert.*
import org.jsoup.Jsoup

class Lab210PageTest {
    private val link="https://uprot.net/msf/example"
    private val reason=IllegalStateException("RELAY_NO_MEDIA")
    @Test fun limitedOffer() {
        assertEquals(link,Lab210Page.offer(link,false,reason))
        assertNull(Lab210Page.offer(link,true,reason))
        assertNull(Lab210Page.offer(link,false,IllegalStateException("HTTP403")))
    }
    @Test fun navigationScope() {
        for(url in listOf("https://uprot.net.example.org/msf/a","https://x@uprot.net/msf/a","http://uprot.net/msf/a","file:///msf/a","https://uprot.net:8000/ms/a")) assertFalse(Lab210Page.allowed(url))
        assertTrue(Lab210Page.allowed("https://maxstream.video/example"))
    }
    @Test fun typedStream() {
        val doc=Jsoup.parse("""<video><source type="application/vnd.apple.mpegurl" src="/play?item=2"></video>""",link)
        val server=Lab210Page.media(doc,link).single()
        assertEquals("https://uprot.net/play?item=2",server.src)
        assertEquals("application/x-mpegURL",server.video?.type)
    }
    @Test fun skipAds() {
        assertTrue(Lab210Page.media(Jsoup.parse("""<aside><video src="/ad.mp4"></video></aside><a href="/download.mp4">link</a>""",link),link).isEmpty())
    }
}

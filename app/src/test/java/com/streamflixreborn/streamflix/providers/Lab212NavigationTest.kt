package com.streamflixreborn.streamflix.providers

import org.junit.Test
import org.junit.Assert.*

class Lab212NavigationTest {
    private val start="https://uprot.net/msf/example?key=x"
    private val title="https://toonitalia.space/example/"
    private fun allowed(link:String)=Lab212Navigation.allowed(link,start,title)
    @Test fun sameService() {
        assertTrue(allowed("https://uprot.net/next?id=1"))
        assertTrue(allowed("https://www.uprot.net/continue"))
        assertTrue(allowed("https://maxstream.video/example"))
    }
    @Test fun sameTitle() {
        assertTrue(allowed("https://toonitalia.space/example?view=1#ep"))
        assertFalse(allowed("https://toonitalia.space/other/"))
    }
    @Test fun rejectUnrelated() {
        for(link in listOf("https://uprot.net.example.org/","https://uprot.net@evil.test/","https://a@uprot.net/ms","https://uprot.net:9999/ms","http://uprot.net/ms","file:///ms","javascript:void(0)","intent://example")) assertFalse(allowed(link))
    }
    @Test fun browserKeepsEpisode() { assertEquals(start,Lab212Navigation.browser(start)) }
    @Test fun onlyDomainInWarning() {
        val msg=Lab212Navigation.warning("https://example.org/private?token=SECRET")
        assertTrue(msg.contains("example.org"))
        assertFalse(msg.contains("private") || msg.contains("SECRET"))
    }
}

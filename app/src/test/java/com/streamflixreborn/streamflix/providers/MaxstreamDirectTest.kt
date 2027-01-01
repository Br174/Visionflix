package com.streamflixreborn.streamflix.providers

import org.junit.Assert.*
import org.junit.Test
import org.jsoup.Jsoup

class MaxstreamDirectTest {
    private val page = "https://example.org/title"
    @Test fun directPlayer() {
        assertEquals("https://maxstream.video/embed/abc?x=1",
            Lab201Playback.maxstream(page, "//maxstream.video/embed/abc?x=1"))
        assertNull(Lab201Playback.maxstream(page, "https://maxstream.video.example.org/embed/a"))
        assertNull(Lab201Playback.maxstream(page, "https://maxstream.video/"))
        assertNull(Lab201Playback.maxstream(page, "https://example.org/maxstream"))
    }

    @Test fun episodeOnlyOnce() {
        val link = "https://maxstream.video/embed/abc"
        val doc = Jsoup.parse("""<div class="episode"><a href="$link">MAXSTREAM</a><a href="$link">HD</a></div>""", page)
        assertEquals(listOf(link), Lab201Playback.links(doc, page).map { it.src })
    }
}

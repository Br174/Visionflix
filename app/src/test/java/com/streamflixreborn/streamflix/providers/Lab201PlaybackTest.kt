package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class Lab201PlaybackTest {
    private val player = Lab201Playback
    private val base = "https://guardaseriex.example/film/un-film/"
    private fun html(value: String) = Jsoup.parse(value,base)

    @Test fun lazyAndRelative() {
        val doc = html("""<iframe src="about:blank" data-src="//player.example/watch/5"></iframe>
            <iframe data-lazy-src="/embed/6"></iframe><iframe src="/embed/6"></iframe>""")
        assertEquals(listOf("https://player.example/watch/5","https://guardaseriex.example/embed/6"),
            player.links(doc,base).map { it.src })
    }
    @Test fun scopedEpisodeAndLeadingZeros() {
        val doc = html("""<div id="season-2"><ul>
            <li><a data-num="2x01" data-link="/wrong/1">1</a></li>
            <li><a data-num="2x02" data-link="/right/2">2</a><div class="mirrors"><a data-link="/more/2">B</a></div></li>
            </ul></div>""")
        assertEquals(listOf("right/2","more/2"),player.episode(doc,base,2,2).map { it.src.substringAfter("example/") })
        assertTrue(player.episode(doc,base,1,2).isEmpty())
    }
    @Test fun noLocalOrAdvertisingLinks() {
        val doc = html("""<iframe src="http://127.0.0.1/a"></iframe><aside><iframe src="/ad"></iframe></aside>
            <iframe src="javascript:alert(1)"></iframe><iframe src="https://user:pass@player.example/watch"></iframe>""")
        assertTrue(player.links(doc,base).isEmpty())
    }
    @Test fun directPlaybackBeforeFrames() {
        val doc = html("""<iframe src="/watch/3"></iframe><video><source src="/media/master.m3u8?token=a%2Bb"></video>""")
        assertEquals("https://guardaseriex.example/media/master.m3u8?token=a%2Bb",player.links(doc,base).first().src)
        assertFalse(player.direct("https://player.example/poster.jpg?x=.mp4"))
        assertTrue(player.direct("https://player.example/film.MP4"))
    }
    @Test fun preserveSignedPathOnSameEngine() {
        assertEquals("https://guardaseriex.example/film/a%20b?q=4",player.page("https://guardaseriex.example","https://guardoserie.study/film/a%20b?q=4#s2","GuardaSerie"))
    }
    @Test fun preserveNumbersInTitle() {
        assertEquals("Rocky 2",player.title("Rocky 2 (1979)"))
        assertEquals("1917",player.title("1917 [HD]"))
    }
    @Test fun seasonNotation() {
        val doc = html("""<p>S02E07 Titolo <a href="https://player.example/show/7">Server</a></p>""")
        val row = EuroPages.rows(doc).single()
        assertEquals(2,row.season)
        assertEquals(7,row.episode)
        assertEquals(1,row.links.size)
    }

    @Test fun exactBridgeHosts() {
        assertEquals("maxstream",player.bridge("https://uprot.net/msf/example"))
        assertEquals("mixdrop",player.bridge("https://clicka.cc/mix/example"))
        assertNull(player.bridge("https://clicka.cc.other.example/mix/example"))
        assertNull(player.bridge("https://clicka.cc/other/example"))
    }
}

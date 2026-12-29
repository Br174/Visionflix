package com.streamflixreborn.streamflix.extractors

import org.junit.Assert.*
import org.junit.Test

class CineOpenMediaPolicyTest {
    @Test fun exactHostRoutingRejectsLookalikes() {
        assertEquals("Turbovid", CineOpenMediaPolicy.engine("https://turbovid.me/asset"))
        assertEquals("DeltaBit", CineOpenMediaPolicy.engine("https://www.deltabit.co/asset"))
        assertEquals("Loadm", CineOpenMediaPolicy.engine("https://mload.cam/asset"))
        assertNull(CineOpenMediaPolicy.engine("https://turbovid.me.example.org/asset"))
        assertNull(CineOpenMediaPolicy.engine("http://turbovid.me/asset"))
        assertNull(CineOpenMediaPolicy.engine("https://turbovid.me@evil.example.org/asset"))
        assertNull(CineOpenMediaPolicy.engine("https://turbovid.me:8443/asset"))
    }
    @Test fun readsOnlyExplicitPublicVideoSources() {
        val page = "https://turbovid.me/authorized/sample"
        assertEquals("https://media.example.org/sample.m3u8", CineOpenMediaPolicy.source(page,
            """<video><source src="https://media.example.org/sample.m3u8" type="application/x-mpegURL"></video>"""))
        assertEquals("https://turbovid.me/media/movie.mp4", CineOpenMediaPolicy.source(page,
            """<video src="/media/movie.mp4"></video>"""))
        assertEquals("https://media.example.org/clip.mp4", CineOpenMediaPolicy.source(page,
            """<script type="application/json">{"sources":[{"file":"https://media.example.org/clip.mp4"}]}</script>"""))
    }
    @Test fun humanOrEncryptedPlayerIsNotBypassed() {
        val page = "https://deltabit.co/authorized/sample"
        assertNull(CineOpenMediaPolicy.source(page,"""<form><input name="imhuman"><video src="https://media.example.org/clip.mp4"></video></form>"""))
        assertNull(CineOpenMediaPolicy.source(page,"""<div class="g-recaptcha"></div><video src="https://media.example.org/clip.mp4"></video>"""))
        assertNull(CineOpenMediaPolicy.source("https://mload.cam/asset","""<script>datas="AAECAwQ=";</script>"""))
        assertNull(CineOpenMediaPolicy.source(page,"""<form><input type="password"></form>"""))
    }
    @Test fun rejectsUnsafeUnsupportedAndUntrustedLinks() {
        val page = "https://mload.cam/asset"
        assertNull(CineOpenMediaPolicy.source(page,"""<video src="http://media.example.org/clip.mp4"></video>"""))
        assertNull(CineOpenMediaPolicy.source(page,"""<video src="https://127.0.0.1/clip.mp4"></video>"""))
        assertNull(CineOpenMediaPolicy.source(page,"""<video src="https://user:pass@media.example.org/clip.mp4"></video>"""))
        assertNull(CineOpenMediaPolicy.source(page,"""<video src="https://media.example.org/clip.mpd"></video>"""))
        assertNull(CineOpenMediaPolicy.source(page,"""<iframe src="https://media.example.org/clip.mp4"></iframe>"""))
        assertNull(CineOpenMediaPolicy.source("https://other.example.org/asset","""<video src="https://media.example.org/clip.mp4"></video>"""))
    }
}

package com.streamflixreborn.streamflix.providers

import org.junit.Assert.*
import org.junit.Test

class Lab194WebFeedTest {
    private val feed = Lab194WebFeed
    private val old = "https://altadefinizione-01.example"
    private val fresh = "https://altadefinizionex.example"

    @Test fun customSourcesArePreservedWithoutDuplicatingTheFeed() {
        val preferred = "https://pastebin.com/raw/KgQ4jTy6"
        val custom = "https://catalog.example/sources"
        assertEquals(listOf(preferred, custom), feed.prioritize(listOf(custom), preferred))
        assertEquals(listOf(preferred, custom), feed.prioritize(
            listOf(custom, "https://pastebin.com/KgQ4jTy6", preferred), preferred))
    }

    @Test fun rawLinesAreReadInOrder() {
        assertEquals(listOf(old, fresh), feed.lines("\uFEFF$old\r\n# skip\n  $fresh \n$old\n"))
    }

    @Test fun domainVariantsUseTheNamedEngine() {
        val mappings = mapOf("streamingunity" to "StreamingCommunity",
            "streamingcommunityz" to "StreamingCommunity", "cb01one" to "CB01",
            "altadefinizionex" to "Altadefinizione01", "guardaseriex" to "GuardaSerie",
            "www.animeworld" to "AnimeWorld", "www.animeunity" to "AnimeUnity",
            "www.animesaturn" to "AnimeSaturn")
        for ((prefix, name) in mappings) assertEquals(name, feed.engine("https://$prefix.example"))
    }

    @Test fun unknownNamesAreNotAssignedByPositionOrPath() {
        assertEquals("Adaptive Cinema", feed.engine("https://example.org/altadefinizione"))
        assertEquals("Adaptive Cinema", feed.engine("https://other-cb01.example"))
    }

    @Test fun obsoleteSelectionCanMoveToVerifiedSuccessor() {
        assertEquals(fresh, feed.replacement("Altadefinizione01", old, setOf(old), listOf(fresh)))
        assertNull(feed.replacement("Altadefinizione01", old, setOf(old), listOf("https://animeworld.example")))
    }

    @Test fun keepCurrentAndManualSelections() {
        assertNull(feed.replacement("Altadefinizione01", old, setOf(old), listOf(fresh, old)))
        assertNull(feed.replacement("Altadefinizione01", old, emptySet(), listOf(fresh)))
        assertNull(feed.replacement("Adaptive Cinema", old, setOf(old), listOf(fresh)))
    }

    @Test fun expiredSelectionRecoversEvenAfterCacheLoss() {
        assertEquals(fresh, feed.successor("Altadefinizione01", old, listOf(fresh)))
        assertNull(feed.successor("Altadefinizione01", old, emptyList()))
        assertNull(feed.successor("Altadefinizione01", old, listOf(fresh, old)))
    }

    @Test fun adaptiveSelectionStaysInSameFamily() {
        val current = "https://eurostreamings.digital"
        val other = "https://other.example"
        assertEquals(current, feed.successor("Adaptive Cinema", "https://eurostreaming.old", listOf(other, current)))
        assertNull(feed.successor("Adaptive Cinema", other, listOf(current)))
        assertNull(feed.successor("Adaptive Cinema", current, listOf(other)))
    }

    @Test fun liveFeedAliases() {
        assertEquals("Altadefinizione01", feed.engine("https://altadefinizionex.ink"))
        assertEquals("CB01", feed.engine("https://cb01one.site"))
        assertEquals("StreamingCommunity", feed.engine("https://streamingunity.day"))
        assertEquals("GuardaSerie", feed.engine("https://guardaseriex.lol"))
    }

    @Test fun euroDifferentLayoutsDoNotReplaceEachOther() {
        assertEquals("Eurostreaming Serie", feed.engine("https://eurostreamings.digital"))
        assertEquals("Eurostreaming Archivio", feed.engine("https://www.eurostreaming.design"))
        assertNull(feed.successor("Eurostreaming Serie","https://eurostreamings.old",listOf("https://eurostreaming.design")))
        assertEquals("https://eurostreamings.new",feed.successor("Eurostreaming Serie","https://eurostreamings.old",listOf("https://eurostreamings.new")))
    }
    @Test fun euroPaginationAndEncodedSearch() {
        val root = "https://eurostreamings.digital"
        assertEquals("$root/page/313/", EuroPages.address(root,false,false,313))
        assertEquals("$root/page/2/?s=Fire+Country", EuroPages.address(root,false,false,2,"Fire Country"))
        assertEquals("$root/archive?type=film&page=2", EuroPages.address(root,true,true,2))
    }
    @Test fun euroCardsExcludeOtherDomainsAndDuplicates() {
        val doc = org.jsoup.Jsoup.parse("""<h2><a href="/abc/">ABC</a></h2><h2><a href="/abc/">ABC</a></h2>
            <h2><a href="https://other.example/def">DEF</a></h2>""","https://eurostreamings.digital/")
        assertEquals("ABC",EuroPages.cards(doc,false).single().title)
    }
    @Test fun euroArchiveTypes() {
        val doc = org.jsoup.Jsoup.parse("""<a href="/detail/tv-1-abc">ABC</a><a href="/detail/film-2-def">DEF</a>""","https://eurostreaming.design/")
        assertEquals(listOf(false,true),EuroPages.cards(doc,true).map { it.movie })
    }
    @Test fun episodeLinksNeverCrossSeasons() {
        val doc = org.jsoup.Jsoup.parse("""<p>1×01 Uno – <a href="https://a.example/one">A</a> – <a href="https://a.example/two">B</a><br>
            2x01 Due – <a href="https://b.example/three">C</a></p><footer><a href="https://other.example/">Altro</a></footer>""","https://eurostreamings.digital/")
        val rows = EuroPages.rows(doc)
        assertEquals(listOf(1,2),rows.map { it.season })
        assertEquals(listOf(2,1),rows.map { it.links.size })
        assertEquals("Due",rows.last().title)
    }

    @Test fun euroArchiveUsesLiveCategoryPath() {
        val root = "https://eurostreamings.digital"
        assertEquals("$root/category/serie-tv-archive/", EuroPages.seriesArchive(root,1))
        assertEquals("$root/category/serie-tv-archive/page/2/", EuroPages.seriesArchive(root,2))
    }
    @Test fun euroRejectsLoopAndExternalRedirects() {
        val from = "https://eurostreaming.design/archive?type=tv"
        assertNull(EuroPages.redirect(from,from,setOf(from)))
        assertNull(EuroPages.redirect(from,"//example.org/",setOf(from)))
        assertNull(EuroPages.redirect(from,"http://eurostreaming.design/",setOf(from)))
        assertEquals("https://eurostreaming.design/archive/",EuroPages.redirect(from,"/archive/",setOf(from)))
    }
    @Test fun euroLivePostLayoutKeepsImageAndExcludesSidebar() {
        val html = """<li class="post type-post"><div class="post-thumb"><a href="/abc/"><img src="/abc.jpg"></a></div>
            <div class="post-content"><h2><a href="/abc/" title="ABC">ABC</a></h2></div></li><aside><h2><a href="/other/">Other</a></h2></aside>"""
        val card = EuroPages.cards(org.jsoup.Jsoup.parse(html,"https://eurostreamings.digital/"),false).single()
        assertEquals("ABC",card.title)
        assertEquals("https://eurostreamings.digital/abc.jpg",card.image)
    }

    @Test fun nonCatalogueInputsStayOutOfAdaptive() {
        for (host in listOf("1337x.to","rargb.to","toastflix.stremio-italia.eu","icv-api.vercel.app","i5hs.k9vo.com"))
            assertTrue(Lab200Sources.nonHtml("https://"+host))
        assertFalse(Lab200Sources.nonHtml("https://streamingunity.day"))
    }
    @Test fun onlyCompatibleManifestCanSupplyVideo() {
        assertTrue(Lab200Sources.declares("""{"types":["movie"],"resources":["stream"]}""","movie"))
        assertFalse(Lab200Sources.declares("""{"types":["movie"],"resources":["catalog"]}""","movie"))
        assertFalse(Lab200Sources.declares("<html>advert</html>","movie"))
        assertEquals(listOf("https://media.example/video.m3u8"),Lab200Sources.direct("""{"streams":[{"url":"https://media.example/video.m3u8"},{"url":"https://localhost/a.mp4"},{"url":"https://media.example/page"}]}"""))
    }
    @Test fun lastPreferredServerStillTriesEarlierOnes() {
        assertEquals("a",Lab200Sources.next(listOf("a","b","c"),"c",setOf("c")))
        assertEquals("b",Lab200Sources.next(listOf("a","b","c"),"a",setOf("a","c")))
        assertNull(Lab200Sources.next(listOf("a","b"),"a",setOf("a","b")))
    }
    @Test fun menuKeepsDistinctGenresAndSupportedArchives() {
        val category = com.streamflixreborn.streamflix.models.Genre("action","Azione")
        val menu = Lab200Library.menu(false,true,listOf(category,category))
        assertEquals(listOf("vv:catalog:series","action"),menu.map { it.id })
    }
    @Test fun localGenreLinksDoNotIncludeExternalAds() {
        val doc = org.jsoup.Jsoup.parse("""<a href="/azione">Azione</a><a href="https://ads.example/azione">Altro</a>""","https://catalog.example/")
        assertEquals("Azione",Lab200Library.genreLinks(doc,"https://catalog.example").single().name)
    }
    @Test fun posterOrHtmlCannotCountAsVideo() {
        assertFalse(Lab200Sources.sample("<html>film</html>".toByteArray()))
        assertTrue(Lab200Sources.sample("#EXTM3U".toByteArray()))
    }

    @Test fun feedDomainsSelectExistingEngines() {
        mapOf("streamingunity" to "StreamingCommunity", "streamingcommunityz" to "StreamingCommunity",
            "cb01one" to "CB01", "altadefinizionex" to "Altadefinizione01",
            "guardaseriex" to "GuardaSerie", "guardoserie" to "GuardaSerie",
            "animeworld" to "AnimeWorld", "animeunity" to "AnimeUnity",
            "animesaturn" to "AnimeSaturn", "eurostreamings" to "Eurostreaming Serie",
            "eurostreaming" to "Eurostreaming Archivio").forEach { (host, expected) ->
            assertEquals(expected, feed.engine("https://www.$host.example"))
        }
        assertEquals("https://guardaseriex.example", feed.successor("GuardaSerie",
            "https://guardoserie.study", listOf("https://guardaseriex.example")))
    }

    @Test fun preserveWorkingOriginalAndSwitchOnlyToVerifiedReplacement() {
        assertEquals(old, feed.chooseVerified(old, listOf(fresh, old)))
        assertEquals(old, feed.chooseVerified("$old/", listOf(old)))
        assertEquals(fresh, feed.chooseVerified(old, listOf(fresh)))
        assertNull(feed.chooseVerified(old, emptyList()))
    }

    @Test fun pastebinSnapshotAndHtmlFallbackDispatchTheSameUrls() {
        val raw = """https://streamingunity.day
https://cb01one.site
https://eurostreamings.digital
https://eurostreaming.design
https://altadefinizionex.ink
https://guardaseriex.lol
https://www.animeworld.ac
https://www.animeunity.so
https://www.animesaturn.net
https://streamingcommunityz.place
https://1337x.to
https://rargb.to
https://icv-api.vercel.app
https://toastflix.stremio-italia.eu
https://i5hs.k9vo.com"""
        val entries = feed.lines(raw)
        assertEquals(15, entries.size)
        assertEquals(entries, feed.pastePage("<textarea id='paste_code'>$raw</textarea>"))
        assertTrue(feed.pastePage("<html>Please sign in</html>").isEmpty())
        val catalogues = entries.filterNot(Lab200Sources::nonHtml)
        assertEquals(listOf("StreamingCommunity","CB01","Eurostreaming Serie","Eurostreaming Archivio",
            "Altadefinizione01","GuardaSerie","AnimeWorld","AnimeUnity","AnimeSaturn","StreamingCommunity"),
            catalogues.map { feed.engine(it) })
    }
}

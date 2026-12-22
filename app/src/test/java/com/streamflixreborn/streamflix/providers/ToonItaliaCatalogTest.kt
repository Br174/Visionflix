package com.streamflixreborn.streamflix.providers

import org.jsoup.Jsoup
import org.junit.Test
import org.junit.Assert.*

class ToonItaliaCatalogTest {
    private val root=ToonItaliaCatalog.root
    @Test fun allowedDomains() {
        assertTrue(ToonItaliaCatalog.valid(root))
        assertTrue(ToonItaliaCatalog.valid("https://toonitalia.space/page/2/"))
        assertFalse(ToonItaliaCatalog.valid("https://toonitalia.xyz.example.org/"))
        assertFalse(ToonItaliaCatalog.valid("https://example.org/"))
    }
    @Test fun cardsAndPosters() {
        val doc=Jsoup.parse("""<article><h2><a href="/abc/">Cartone</a></h2><img data-src="/a.jpg"></article>
            <h2><a href="/abc/">Ripetuto</a></h2><h2><a href="/def/">Film SUB ITA</a></h2>
            <h2><a href="https://example.org/spot">Altro</a></h2>""",root+"/")
        val item=ToonItaliaCatalog.cards(doc).single()
        assertEquals(root+"/abc/",item.id)
        assertEquals(root+"/a.jpg",item.image)
    }
    @Test fun seasonIsolation() {
        val doc=Jsoup.parse("""<table><tr><th>Stagione 1</th></tr>
          <tr><td>Cartone 01x01</td><td><a href="https://uprot.net/msf/a">MaxStream</a></td><td><a href="https://uprot.net/msf/b">Scarica</a></td></tr>
          <tr><th>Stagione 2</th></tr><tr><td>Episodio 1</td><td><a href="https://uprot.net/msf/c">MaxStream</a></td></tr></table>""",root)
        val rows=ToonItaliaCatalog.rows(doc)
        assertEquals(listOf("https://uprot.net/msf/a"),ToonItaliaCatalog.select(rows,1,1))
        assertEquals(listOf("https://uprot.net/msf/c"),ToonItaliaCatalog.select(rows,2,1))
        assertTrue(ToonItaliaCatalog.select(rows,2,2).isEmpty())
    }
    @Test fun movie() {
        val doc=Jsoup.parse("""<table><tr><td>..</td><td><a href="https://uprot.net/msf/film">MaxStream</a></td>
        <td><a download href="https://example.org/p.mp4">File</a></td></tr></table>""",root)
        assertEquals(listOf("https://uprot.net/msf/film"),ToonItaliaCatalog.select(ToonItaliaCatalog.rows(doc),0,0))
    }

    @Test fun noFalsePositiveForUnavailableSite() {
        val page=Jsoup.parse("""<title>ToonItalia</title><article><h2><a href="/abc/">Cartone</a></h2></article>""",ToonItaliaCatalog.alternate)
        assertTrue(ToonItaliaCatalog.index(page))
        page.title("Domain for sale")
        assertFalse(ToonItaliaCatalog.index(page))
    }
    @Test fun nonTableEpisodesAndUnavailableEpisode() {
        val page=Jsoup.parse("""<div class="entry-content"><p>Serie 02x01 <a href="https://uprot.net/msf/a">MaxStream</a></p>
        <p>Serie 02x02 <a href="https://uprot.net/msf/b">Scarica</a></p></div>""",root)
        val rows=ToonItaliaCatalog.rows(page)
        assertEquals(2,rows.size)
        assertTrue(ToonItaliaCatalog.select(rows,2,2).isEmpty())
        assertEquals(1,ToonItaliaCatalog.select(rows,2,1).size)
    }
}

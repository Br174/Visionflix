package com.streamflixreborn.streamflix.utils

import org.junit.Assert.*
import org.junit.Test

class LocalXmlTvGuideTest {
    @Test fun readsOnlyScheduleMetadata() {
        val xml = """<tv><channel id="demo"><display-name>Canale demo</display-name></channel>
            <programme channel="demo" start="20261222130000 +0100" stop="20261222140000 +0100">
            <title>Programma dimostrativo</title><url>ignored</url></programme></tv>"""
        val rows = LocalXmlTvGuide.parse(xml.byteInputStream())
        assertEquals(1, rows.size)
        assertEquals("Canale demo", rows[0].channel)
        assertEquals("Programma dimostrativo", rows[0].title)
        assertEquals(3600000L, rows[0].stop - rows[0].start)
        assertTrue(LocalXmlTvGuide.visibleAt(rows, rows[0].stop).isEmpty())
    }

    @Test fun rejectsExternalEntity() {
        val xml = """<!DOCTYPE tv [<!ENTITY x SYSTEM "file:///example">]><tv>&x;</tv>"""
        try { LocalXmlTvGuide.parse(xml.byteInputStream()); fail("DTD accepted") }
        catch (_: IllegalArgumentException) { }
    }
}

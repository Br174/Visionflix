package com.streamflixreborn.streamflix.utils

import org.w3c.dom.Element
import org.xml.sax.SAXException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** Only local schedule metadata: no URLs, web discovery or video playback. */
internal object LocalXmlTvGuide {
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_PROGRAMS = 20_000
    data class Programme(val channel: String, val title: String, val start: Long, val stop: Long)

    fun parse(input: InputStream): List<Programme> {
        val bytes = input.use { stream ->
            val out = ByteArrayOutputStream()
            val block = ByteArray(8192)
            while (true) {
                val count = stream.read(block)
                if (count < 0) break
                require(out.size() + count <= MAX_BYTES) { "File XMLTV troppo grande" }
                out.write(block, 0, count)
            }
            out.toByteArray()
        }
        val text = bytes.toString(Charsets.UTF_8)
        require(!text.contains("<!DOCTYPE", ignoreCase = true) && !text.contains("<!ENTITY", ignoreCase = true)) {
            "Dichiarazioni XML esterne non supportate"
        }
        // Decode as UTF-8 then re-encode so alternate input encodings cannot evade the check.
        require(!text.contains('\u0000')) { "Codifica XMLTV non valida" }
        val parser = DocumentBuilderFactory.newInstance().apply {
            isExpandEntityReferences = false
        }.newDocumentBuilder()
        parser.setEntityResolver { _, _ -> throw SAXException("Entità esterne non consentite") }
        val doc = parser.parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
        require(doc.documentElement.tagName == "tv") { "Formato XMLTV non valido" }
        val channels = mutableMapOf<String, String>()
        val channelNodes = doc.getElementsByTagName("channel")
        for (i in 0 until channelNodes.length) {
            val node = channelNodes.item(i) as? Element ?: continue
            val id = node.getAttribute("id")
            val title = node.getElementsByTagName("display-name").item(0)?.textContent?.trim().orEmpty()
            if (id.isNotBlank()) channels[id] = title.ifBlank { id }
        }
        val rows = doc.getElementsByTagName("programme")
        require(rows.length <= MAX_PROGRAMS) { "Troppi programmi nel file" }
        val programmes = ArrayList<Programme>()
        for (i in 0 until rows.length) {
            val node = rows.item(i) as? Element ?: continue
            val start = timestamp(node.getAttribute("start")) ?: continue
            val stop = timestamp(node.getAttribute("stop")) ?: continue
            val id = node.getAttribute("channel")
            val title = node.getElementsByTagName("title").item(0)?.textContent?.trim().orEmpty()
            if (id.isBlank() || title.isBlank() || stop <= start) continue
            programmes += Programme(channels[id] ?: id, title, start, stop)
        }
        return programmes.distinct().sortedBy { it.start }
    }

    private fun timestamp(value: String): Long? {
        val text = value.trim()
        if (!Regex("^[0-9]{14} [+-][0-9]{4}$").matches(text)) return null
        val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT).apply { isLenient = false }
        val position = ParsePosition(0)
        val time = format.parse(text, position) ?: return null
        return time.time.takeIf { position.index == text.length }
    }

    fun visibleAt(programmes: List<Programme>, now: Long, limit: Int = 50): List<Programme> =
        programmes.asSequence().filter { it.stop > now }.sortedBy { it.start }.take(limit.coerceIn(1, 200)).toList()
}

package com.streamflixreborn.streamflix.utils

import java.util.Locale

/** Audio evidence never comes from TMDb original language or provider country. */
internal object Lab186AudioEvidencePolicy {
    enum class Evidence { ITALIAN, FOREIGN, UNKNOWN }
    private val itCodes = setOf("it", "ita", "italian", "italiano", "italiana")
    private val unknownCodes = setOf("", "und", "unknown", "none", "mul", "zxx", "mis")
    private val knownLanguageCodes by lazy {
        Locale.getISOLanguages().flatMap { code ->
            listOfNotNull(code, runCatching { Locale(code).getISO3Language() }.getOrNull())
        }.toSet() + setOf("english","inglese","french","francese","german","tedesco","spanish","spagnolo","fre","ger","chi","cze","dut","gre","rum","slo","wel","per")
    }
    private val attribute = Regex("""(?:^|,)\s*([A-Za-z-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^,]*))""")
    private val subtitleOnly = Regex("""(?i)\b(?:sub[\s._-]*ita|subbed|sottotitolat[oaie]|vost(?:fr)?|v\.o\.\s*sub)\b""")

    fun explicitlySubtitleOnly(title: String, quality: String? = null): Boolean =
        subtitleOnly.containsMatchIn(title + " " + quality.orEmpty())

    fun classifyAudioLanguages(codes: List<String?>): Evidence {
        val normalized = codes.mapNotNull {
            it?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-')?.substringBefore('-')
        }.filter { it !in unknownCodes }
        if (normalized.isEmpty()) return Evidence.UNKNOWN
        if (normalized.any { it in itCodes }) return Evidence.ITALIAN
        if (codes.size > normalized.size || normalized.any { it !in knownLanguageCodes }) return Evidence.UNKNOWN
        return Evidence.FOREIGN
    }


    // Catalogue edition labels are weaker than observed audio. Never read arbitrary
    // words in a film title, country, synopsis or subtitle language as audio proof.
    private val sourceItalian = Regex("""(?i)(?:^|[^\p{L}\p{N}])(?:ita|italiano|italian|it[-_]it|it)(?=$|[^\p{L}\p{N}])""")
    private val sourceForeign = Regex("""(?i)(?:^|[^\p{L}\p{N}])(?:eng|english|inglese|fra|fre|french|francese|deu|german|tedesco|spa|spanish|spagnolo)(?=$|[^\p{L}\p{N}])""")
    private val multiUnknown = Regex("""(?i)\b(?:multi(?:audio)?|dual(?:\s+audio)?|multiple|und)\b""")
    private val subtitleLabel = Regex("""(?i)\b(?:sub(?:title|titles|s)?|sottotitol\w*|cc|vost\w*)\b""")
    private val cardTag = Regex("""\[([^\]]+)\]|\(([^)]+)\)""")
    private val editionTag = Regex("""(?i)^(?:(?:audio|dub|doppiato|lingua)\s*[:=-]?\s*)?(?:ita|italiano|italian|it[-_]it|it|eng|english|inglese|fra|fre|french|francese|deu|german|tedesco|spa|spanish|spagnolo)(?:\s*[/+&,-]\s*(?:ita|italiano|italian|it[-_]it|it|eng|english|inglese|fra|fre|french|francese|deu|german|tedesco|spa|spanish|spagnolo))*$""")
    fun declaredCatalogueAudio(title: String, quality: String?): Evidence {
        val tags = cardTag.findAll(title).map { it.groupValues[1].ifEmpty { it.groupValues[2] }.trim() }
            .filter { editionTag.matches(it) }.toList()
        val field = quality.orEmpty()
        if (subtitleLabel.containsMatchIn(field) || explicitlySubtitleOnly(title, quality))
            return Evidence.UNKNOWN
        val declarations = (tags + field).joinToString(" ")
        if (sourceItalian.containsMatchIn(declarations)) return Evidence.ITALIAN
        if (sourceForeign.containsMatchIn(declarations) && !multiUnknown.containsMatchIn(declarations))
            return Evidence.FOREIGN
        return Evidence.UNKNOWN
    }

    fun catalogueEvidence(observed: Evidence, title: String, quality: String?): Evidence =
        if (observed != Evidence.UNKNOWN) observed else declaredCatalogueAudio(title, quality)

    fun stripCatalogueTags(title: String): String =
        cardTag.replace(title) { match ->
            if (editionTag.matches(match.groupValues[1].ifEmpty { match.groupValues[2] }.trim())) " " else match.value
        }.trim()

    // A media track label is a declaration only when its language field is unknown.
    // A known contradictory ISO language must never be overridden by the label.
    fun trackEvidence(language: String?, label: String?): Evidence {
        val coded = classifyAudioLanguages(listOf(language))
        if (coded != Evidence.UNKNOWN) return coded
        val text = label.orEmpty().trim()
        return if (editionTag.matches(text)) declaredCatalogueAudio("", text) else Evidence.UNKNOWN
    }

    fun audioLanguagesFromHlsMaster(manifest: String): List<String?> =
        manifest.lineSequence().map { it.trim() }
            .filter { it.startsWith("#EXT-X-MEDIA:", ignoreCase = true) }
            .mapNotNull { line ->
                val attrs = attribute.findAll(line.substringAfter(':'))
                    .associate { m ->
                        m.groupValues[1].uppercase(Locale.ROOT) to
                            m.groupValues[2].ifEmpty {
                                m.groupValues[3].ifEmpty { m.groupValues[4] }
                            }.trim()
                    }
                if (!attrs["TYPE"].equals("AUDIO", ignoreCase = true)) null
                else attrs["LANGUAGE"] ?: attrs["NAME"]?.takeIf {
                    it.lowercase(Locale.ROOT) in itCodes ||
                        it.lowercase(Locale.ROOT) in setOf("english", "french", "spanish", "german")
                } ?: "und"
            }.toList()

    fun permitsMovie(strict: Boolean, manifest: String?): Boolean =
        !strict || (manifest != null && manifest.trimStart().startsWith("#EXTM3U") &&
            fromHlsMaster(manifest) == Evidence.ITALIAN)

    fun fromHlsMaster(manifest: String): Evidence =
        classifyAudioLanguages(audioLanguagesFromHlsMaster(manifest))
}

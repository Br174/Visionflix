package com.streamflixreborn.streamflix.utils

import org.junit.Assert.*
import org.junit.Test

class ItalianTrailerPolicyTest {
    private fun video(key: String, lang: String?, type: TMDb3.Video.VideoType = TMDb3.Video.VideoType.TRAILER) =
        TMDb3.Video(id=key, key=key, iso639=lang, site=TMDb3.Video.VideoSite.YOUTUBE, type=type)

    @Test fun italianBeforeEnglishRegardlessOfOrder() {
        assertEquals("https://www.youtube.com/watch?v=Italian1234",
            ItalianTrailerPolicy.select(listOf(video("English1234", "en"), video("Italian1234", "it"))))
    }

    @Test fun foreignLanguageIsFallbackOnly() {
        assertEquals("https://www.youtube.com/watch?v=English1234",
            ItalianTrailerPolicy.select(listOf(video("Invalid URL", "it"), video("English1234", "en"))))
    }

    @Test fun ignoresNonTrailerClipsAndInvalidLinks() {
        assertNull(ItalianTrailerPolicy.select(listOf(video("Italian1234", "it", TMDb3.Video.VideoType.CLIP), video("https://evil", "it"))))
        assertNull(ItalianTrailerPolicy.select(null))
    }

    @Test fun italianTitleEvidenceDoesNotConfuseCaptionsWithDub() {
        val italianName = video("Italian1234", null).copy(name="Trailer ufficiale italiano")
        val subtitles = video("English1234", "en").copy(name="Trailer sottotitolato in italiano")
        assertTrue(ItalianTrailerPolicy.isItalian(italianName))
        assertFalse(ItalianTrailerPolicy.isItalian(subtitles))
        assertEquals("https://www.youtube.com/watch?v=Italian1234", ItalianTrailerPolicy.select(listOf(subtitles, italianName)))
    }

    @Test fun orderedFallbacksKeepItalianFirstAndRemoveDuplicates() {
        val italian = video("Italian1234", "it")
        val english = video("English1234", "en")
        assertEquals(listOf("https://www.youtube.com/watch?v=Italian1234",
            "https://www.youtube.com/watch?v=English1234"),
            ItalianTrailerPolicy.ordered(listOf(english, italian, italian)))
    }

    @Test fun italianTeaserBeforeForeignTrailer() {
        assertEquals("https://www.youtube.com/watch?v=Italian1234",
            ItalianTrailerPolicy.select(listOf(video("English1234", "en"), video("Italian1234", "it", TMDb3.Video.VideoType.TEASER))))
    }

    @Test fun englishAndOriginalRemainCandidatesEvenWhenItalianMetadataExists() = kotlinx.coroutines.runBlocking {
        val queried = java.util.Collections.synchronizedList(mutableListOf<String>())
        val found = ItalianTrailerPolicy.collectPreview(emptyList(), { "ja" }) { locale ->
            queried.add(locale)
            when (locale) {
                "it-IT" -> listOf(video("Italian1234", "it"))
                "en-US" -> listOf(video("English1234", "en"))
                "ja-JP" -> listOf(video("Japanese123", "ja"))
                else -> emptyList()
            }
        }
        assertEquals(listOf("https://www.youtube.com/watch?v=Italian1234",
            "https://www.youtube.com/watch?v=English1234",
            "https://www.youtube.com/watch?v=Japanese123"), found)
        assertEquals(setOf("it-IT", "en-US", "ja-JP"), queried.toSet())
    }

    @Test fun englishBeforeOtherForeignLanguageAndNoSubtitleFalsePositive() {
        val english = video("English1234", "en")
        val japanese = video("Japanese123", "ja").copy(publishedAt="2026-01-01")
        val subtitled = video("Subtitle123", "it").copy(name="Trailer sottotitolato in italiano")
        assertFalse(ItalianTrailerPolicy.isItalian(subtitled))
        assertEquals("https://www.youtube.com/watch?v=English1234",
            ItalianTrailerPolicy.ordered(listOf(japanese, english)).first())
    }

    @Test fun italianMetadataAndFallbackRequestDoNotBlockEachOther() = kotlinx.coroutines.runBlocking {
        val englishStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
        val found = ItalianTrailerPolicy.collectPreview(emptyList(), { "it" }) { locale ->
            when (locale) {
                "it-IT" -> if (kotlinx.coroutines.withTimeoutOrNull(500L) { englishStarted.await() } != null)
                    listOf(video("Italian1234", "it")) else emptyList()
                "en-US" -> {
                    englishStarted.complete(Unit)
                    listOf(video("English1234", "en"))
                }
                else -> emptyList()
            }
        }
        assertEquals("https://www.youtube.com/watch?v=Italian1234", found.first())
        assertTrue(found.any { it.endsWith("English1234") })
    }

    @Test fun italianArchiveTrailerNameMarkersWithoutConfusingSubtitles() {
        val archive = video("Italian1234", null).copy(name="Film storico (1960) - Trailer ufficiale ITA")
        val sub = video("Subtitle123", "it").copy(name="Trailer originale [SUB. ITA]")
        assertTrue(ItalianTrailerPolicy.isItalian(archive))
        assertFalse(ItalianTrailerPolicy.isItalian(sub))
        assertEquals("https://www.youtube.com/watch?v=Italian1234", ItalianTrailerPolicy.select(listOf(sub, archive)))
    }

    @Test fun variedItalianAudioMarkersAreRankedAboveEnglishButNotSubtitles() {
        val english = video("English1234", "en")
        for (marker in listOf("Trailer ITA ufficiale", "Trailer - versione italiana",
            "Trailer in lingua italiana", "Italian trailer", "Trailer doppiato in italiano")) {
            val italian = video("Italian1234", null).copy(name=marker)
            assertTrue(marker, ItalianTrailerPolicy.isItalian(italian))
            assertEquals(marker, "https://www.youtube.com/watch?v=Italian1234",
                ItalianTrailerPolicy.select(listOf(english, italian)))
        }
        for (marker in listOf("Trailer originale con sottotitoli italiani", "Trailer ENG SUB ITA",
            "Trailer with Italian subtitles", "Trailer [Italian CC]")) {
            assertFalse(marker, ItalianTrailerPolicy.isItalian(video("Subtitle123", "it").copy(name=marker)))
        }
    }

    @Test fun boundedPreviewReservesOneOtherLanguageAfterEnglishCandidates() {
        val italian = video("Italian1234", "it")
        val english = (1..6).map { video("English000$it", "en") }
        val japanese = video("Japanese123", "ja")
        val result = ItalianTrailerPolicy.previewOrdered(listOf(italian) + english + japanese)
        assertEquals(6, result.size)
        assertTrue(result.first().endsWith("Italian1234"))
        assertTrue(result.last().endsWith("Japanese123"))
    }

}

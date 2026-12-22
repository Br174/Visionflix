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
}

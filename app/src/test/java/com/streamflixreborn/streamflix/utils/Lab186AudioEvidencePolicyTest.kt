package com.streamflixreborn.streamflix.utils

import org.junit.Assert.*
import org.junit.Test

class Lab186AudioEvidencePolicyTest {
    @Test fun subtitleOnlyIsNotItalianDub() {
        assertTrue(Lab186AudioEvidencePolicy.explicitlySubtitleOnly("Film - SUB ITA"))
        assertTrue(Lab186AudioEvidencePolicy.explicitlySubtitleOnly("Film", "SUB ITA"))
        assertTrue(Lab186AudioEvidencePolicy.explicitlySubtitleOnly("Film VOSTFR"))
        assertFalse(Lab186AudioEvidencePolicy.explicitlySubtitleOnly("Italian Job", "HD"))
        assertFalse(Lab186AudioEvidencePolicy.explicitlySubtitleOnly("Film ITA", "HD"))
        assertFalse(Lab186AudioEvidencePolicy.explicitlySubtitleOnly("Film originale italiano", "HD"))
    }
    @Test fun onlyDeclaredAudioTagsCountAndLanguagesMatchExactly() {
        val en = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="English",LANGUAGE="en",DEFAULT=YES
            #EXT-X-STREAM-INF:BANDWIDTH=1250000,AUDIO="a"
        """.trimIndent()
        assertEquals(Lab186AudioEvidencePolicy.Evidence.FOREIGN,
            Lab186AudioEvidencePolicy.fromHlsMaster(en))
        val italian = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=SUBTITLES,NAME="Italiano",LANGUAGE="it"
            #EXT-X-MEDIA:TYPE=AUDIO,NAME="English",LANGUAGE="en"
            #EXT-X-MEDIA:TYPE=AUDIO,NAME="Italiano",LANGUAGE="ita"
        """.trimIndent()
        assertEquals(Lab186AudioEvidencePolicy.Evidence.ITALIAN,
            Lab186AudioEvidencePolicy.fromHlsMaster(italian))
        assertEquals(Lab186AudioEvidencePolicy.Evidence.UNKNOWN,
            Lab186AudioEvidencePolicy.fromHlsMaster("#EXT-X-MEDIA:TYPE=SUBTITLES,NAME=\"Italiano\",LANGUAGE=\"it\""))
    }
    @Test fun unknownAudioNeverProvesDubbedAndDoesNotForceWrongExclusion() {
        assertEquals(Lab186AudioEvidencePolicy.Evidence.UNKNOWN,
            Lab186AudioEvidencePolicy.classifyAudioLanguages(listOf("und")))
        assertEquals(Lab186AudioEvidencePolicy.Evidence.UNKNOWN,
            Lab186AudioEvidencePolicy.classifyAudioLanguages(listOf("en", null)))
        assertEquals(Lab186AudioEvidencePolicy.Evidence.FOREIGN,
            Lab186AudioEvidencePolicy.classifyAudioLanguages(listOf("eng")))
        assertEquals(Lab186AudioEvidencePolicy.Evidence.ITALIAN,
            Lab186AudioEvidencePolicy.classifyAudioLanguages(listOf("ita", "eng")))
    }

    @Test fun strictFilmNoEvidenceNoPoster() {
        assertFalse(Lab186AudioEvidencePolicy.permitsMovie(true,null))
        assertFalse(Lab186AudioEvidencePolicy.permitsMovie(true,"#EXTM3U\n#EXT-X-MEDIA:TYPE=SUBTITLES,LANGUAGE=\"it\""))
        assertFalse(Lab186AudioEvidencePolicy.permitsMovie(true,"#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,LANGUAGE=\"und\""))
    }
    @Test fun strictFilmAcceptsItalianDubAlongsideEnglish() {
        val english = "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,LANGUAGE=\"en\""
        assertFalse(Lab186AudioEvidencePolicy.permitsMovie(true,english))
        assertTrue(Lab186AudioEvidencePolicy.permitsMovie(true,english+"\n#EXT-X-MEDIA:TYPE=AUDIO,LANGUAGE=\"it-IT\""))
    }
    @Test fun disabledFilterKeepsUnknownAndForeign() {
        assertTrue(Lab186AudioEvidencePolicy.permitsMovie(false,null))
        assertTrue(Lab186AudioEvidencePolicy.permitsMovie(false,"#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,LANGUAGE=\"fr\""))
    }

    @Test fun catalogueEditionTagsRecognizeItalianWithoutInventingAudio() {
        val p = Lab186AudioEvidencePolicy
        val e = Lab186AudioEvidencePolicy.Evidence.ITALIAN
        val unknown = Lab186AudioEvidencePolicy.Evidence.UNKNOWN
        val foreign = Lab186AudioEvidencePolicy.Evidence.FOREIGN
        assertEquals(e, p.declaredCatalogueAudio("Film [ITA-ENG]", "HD"))
        assertEquals(e, p.declaredCatalogueAudio("Film (ITA)", null))
        assertEquals(e, p.declaredCatalogueAudio("Film", "1080p Audio ITA/ENG"))
        assertEquals(e, p.declaredCatalogueAudio("Film", "it-IT"))
        assertEquals(e, p.declaredCatalogueAudio("Film", "Italiano"))
        assertEquals(unknown, p.declaredCatalogueAudio("The Italian Job", "HD"))
        assertEquals(unknown, p.declaredCatalogueAudio("Film [SUB ITA]", "HD"))
        assertEquals(unknown, p.declaredCatalogueAudio("Film", "English subtitles ITA"))
        assertEquals(unknown, p.declaredCatalogueAudio("Film", "Dual Audio"))
        assertEquals(foreign, p.declaredCatalogueAudio("Film", "Audio ENG"))
        assertEquals(unknown, p.declaredCatalogueAudio("Film", "ENG multi audio"))
        assertEquals(foreign, p.catalogueEvidence(foreign, "Film [ITA]", null))
        assertEquals(e, p.catalogueEvidence(e, "Film", "ENG"))
        assertEquals("Film", p.stripCatalogueTags("Film [ITA-ENG]"))
    }

    @Test fun unknownTrackCodeIsNotProofOfForeignAndTrackLabelIsSecondary() {
        val p = Lab186AudioEvidencePolicy
        assertEquals(Lab186AudioEvidencePolicy.Evidence.UNKNOWN, p.classifyAudioLanguages(listOf("qaa")))
        assertEquals(Lab186AudioEvidencePolicy.Evidence.UNKNOWN, p.classifyAudioLanguages(listOf("en", "und")))
        assertEquals(Lab186AudioEvidencePolicy.Evidence.ITALIAN, p.trackEvidence("und", "Audio Italiano"))
        assertEquals(Lab186AudioEvidencePolicy.Evidence.FOREIGN, p.trackEvidence("en", "Italiano"))
        assertEquals(Lab186AudioEvidencePolicy.Evidence.UNKNOWN, p.trackEvidence(null, "Track 1"))
    }

}

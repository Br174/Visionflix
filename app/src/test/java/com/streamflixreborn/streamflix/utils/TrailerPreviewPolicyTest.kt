package com.streamflixreborn.streamflix.utils

import org.junit.Assert.*
import org.junit.Test

class TrailerPreviewPolicyTest {
  @Test fun compactCardMetadata() {
    assertEquals("Film · 2026", TrailerPreviewPolicy.cardLabel("Film", "2026"))
    assertEquals("Serie · 2024", TrailerPreviewPolicy.cardLabel("Serie", "2024"))
    assertEquals("Film", TrailerPreviewPolicy.cardLabel("Film", null))
    assertEquals("TV", TrailerPreviewPolicy.cardLabel("TV", null))
    assertEquals("Anime", TrailerPreviewPolicy.cardType("Serie", listOf("Anime"), emptyList()))
    assertEquals("Cartone", TrailerPreviewPolicy.cardType("Film", emptyList(), listOf("16")))
    assertEquals("TV", TrailerPreviewPolicy.cardType("Serie", emptyList(), emptyList(), true))
    assertEquals("Serie", TrailerPreviewPolicy.cardType("Serie", emptyList(), emptyList()))
  }
  @Test fun cinematicArtworkMayExtendButVideoRemainsWithinHero() {
    assertEquals(396, TrailerPreviewPolicy.featuredArtHeight(300,96))
    assertEquals(270, TrailerPreviewPolicy.featuredVideoHeight(300,270))
    assertEquals(300, TrailerPreviewPolicy.featuredVideoHeight(300,396))
  }
  @Test fun timingAndDimensions() {
    assertEquals(3000L, TrailerPreviewPolicy.delayMillis(3001))
    assertEquals(1000L, TrailerPreviewPolicy.delayMillis(1))
    assertEquals(8000L, TrailerPreviewPolicy.delayMillis(10000))
    assertEquals(445, TrailerPreviewPolicy.expandedWidth(135,20))
    assertEquals(200, TrailerPreviewPolicy.posterHeight(180))
    assertEquals(0, TrailerPreviewPolicy.previewLeft(0,135,20,0,910))
    assertEquals(155, TrailerPreviewPolicy.previewLeft(155,135,20,0,910))
    assertEquals(155, TrailerPreviewPolicy.previewLeft(310,135,20,0,910))
    assertEquals(310, TrailerPreviewPolicy.previewLeft(465,135,20,0,910))
    assertEquals(310, TrailerPreviewPolicy.previewLeft(620,135,20,0,910))
    assertEquals(465, TrailerPreviewPolicy.previewLeft(775,135,20,0,910))
  }
  @Test fun neighboringPostersSlideWithoutBeingCovered() {
    assertEquals(0, TrailerPreviewPolicy.siblingOffset(0,155,135,155,445))
    assertEquals(310, TrailerPreviewPolicy.siblingOffset(310,155,135,155,445))
    assertEquals(-155, TrailerPreviewPolicy.siblingOffset(155,310,135,155,445))
    assertEquals(155, TrailerPreviewPolicy.siblingOffset(465,310,135,155,445))
    assertEquals(-310, TrailerPreviewPolicy.siblingOffset(465,775,135,465,445))
  }
  @Test fun onlyVerifiedTmdbIdsAndBoundedTrailerFallbacks() {
    assertEquals(123, TrailerPreviewPolicy.verifiedTmdbId("TMDb (it)", "123")!!)
    assertNull(TrailerPreviewPolicy.verifiedTmdbId("Other provider", "123"))
    assertNull(TrailerPreviewPolicy.verifiedTmdbId(null, "123"))
    assertNull(TrailerPreviewPolicy.verifiedTmdbId("TMDb (it)", "-1"))
    assertEquals(listOf("abcdefghijk", "12345678901", "ABCDEFGHIJK"),
        TrailerPreviewPolicy.trailerCandidates(listOf("abcdefghijk","bad","abcdefghijk","12345678901"), "ABCDEFGHIJK"))
  }
  @Test fun nativeAudioRequiresRenderedVideoAndMoreValidCandidatesAreAllowed() {
    assertEquals(0f, TrailerPreviewPolicy.nativeAudioVolume(true, false, true), 0f)
    assertEquals(0f, TrailerPreviewPolicy.nativeAudioVolume(true, true, false), 0f)
    assertEquals(1f, TrailerPreviewPolicy.nativeAudioVolume(true, true, true), 0f)
    assertEquals(0f, TrailerPreviewPolicy.nativeAudioVolume(false, true, true), 0f)
    assertEquals(6, TrailerPreviewPolicy.trailerCandidates((1..10).map { "%011d".format(it) }, null).size)
    assertEquals(0.46f, TrailerPreviewPolicy.FEATURED_FADE_FRACTION, 0f)
  }
  @Test fun onlyOfficialVideoIds() {
    assertEquals("abcdefghijk", TrailerPreviewPolicy.videoId("https://www.youtube.com/watch?v=abcdefghijk"))
    assertNull(TrailerPreviewPolicy.videoId("https://www.youtube.com.example.org/watch?v=abcdefghijk"))
    assertNull(TrailerPreviewPolicy.videoId("https://www.youtube.com@elsewhere.org/watch?v=abcdefghijk"))
    assertNull(TrailerPreviewPolicy.videoId("http://youtu.be/abcdefghijk"))
  }

  @Test fun previewMustHaveThreeCardWidthAndOfficialAudioRespectsSetting() {
    val width = TrailerPreviewPolicy.expandedWidth(135,20)
    assertFalse(TrailerPreviewPolicy.expansionReady(135,width))
    assertFalse(TrailerPreviewPolicy.expansionReady(0,width))
    assertTrue(TrailerPreviewPolicy.expansionReady(width,width))
    assertTrue(TrailerPreviewPolicy.officialAudioCommand(true).contains("setVolume(100)"))
    assertTrue(TrailerPreviewPolicy.officialAudioCommand(true).contains("unMute()"))
    assertEquals("e.target.mute();", TrailerPreviewPolicy.officialAudioCommand(false))
  }

}

package com.streamflixreborn.streamflix.trailers

import org.junit.Assert.assertTrue
import org.junit.Test

class NewPipeExtractorRuntimeTest {
    @Test
    fun newPipeExtractorIsLinkedThroughTheVisionRuntimeBoundary() {
        assertTrue(NewPipeExtractorRuntime.isBundled)
    }
}

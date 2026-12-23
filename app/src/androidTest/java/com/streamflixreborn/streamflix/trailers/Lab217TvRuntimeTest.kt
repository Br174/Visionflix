package com.streamflixreborn.streamflix.trailers

import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.schabi.newpipe.extractor.utils.Utils

@RunWith(AndroidJUnit4::class)
class Lab217TvRuntimeTest {
    @Test fun newPipeEncodingActuallyWorksOnOldAndroid() {
        assertEquals("a b è", Utils.decodeUrlUtf8("a+b+%C3%A8"))
        assertEquals("a b è", Utils.decodeUrlUtf8(Utils.encodeUrlUtf8("a b è")))
    }

    @Test fun repeatedNativePlayerCreationAndReleaseOnAndroid() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            repeat(3) {
                val texture = android.view.TextureView(instrumentation.targetContext)
                val player = ExoPlayer.Builder(instrumentation.targetContext).build()
                try {
                    player.setVideoTextureView(texture)
                    player.clearVideoTextureView(texture)
                } finally {
                    player.release()
                }
            }
        }
    }

    @Test fun repeatedPreviewStopRestoresLayout() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val root = androidx.constraintlayout.widget.ConstraintLayout(context)
            val poster = android.widget.ImageView(context)
            root.addView(poster)
            val preview = com.streamflixreborn.streamflix.utils.FocusTrailerPreview(root,poster)
            repeat(5) {
                preview.stop(false)
                assertFalse(preview.isShowing)
                assertEquals(1,root.childCount)
            }
        }
    }
}

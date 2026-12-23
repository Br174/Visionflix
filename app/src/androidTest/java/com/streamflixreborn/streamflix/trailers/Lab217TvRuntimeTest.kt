package com.streamflixreborn.streamflix.trailers

import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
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

    @Test fun nativePlayerRendersSyntheticVideoWithoutNetwork() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val clip = java.io.File(instrumentation.targetContext.cacheDir, "lab217-synthetic-preview.mp4")
        instrumentation.context.assets.open("lab217-synthetic-preview.mp4").use { input ->
            clip.outputStream().use { input.copyTo(it) }
        }
        val finished = CountDownLatch(1)
        val problem = AtomicReference<PlaybackException?>()
        var player: ExoPlayer? = null
        var texture: android.graphics.SurfaceTexture? = null
        var surface: android.view.Surface? = null
        try {
            instrumentation.runOnMainSync {
                texture = android.graphics.SurfaceTexture(false).apply { setDefaultBufferSize(320,180) }
                surface = android.view.Surface(requireNotNull(texture))
                player = ExoPlayer.Builder(instrumentation.targetContext).build().apply {
                    setVideoSurface(surface)
                    addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() { finished.countDown() }
                        override fun onPlayerError(error: PlaybackException) {
                            problem.set(error)
                            finished.countDown()
                        }
                    })
                    setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(clip)))
                    prepare()
                    play()
                }
            }
            assertTrue("No video frame rendered in 15 seconds", finished.await(15, TimeUnit.SECONDS))
            assertNull("Native player reported playback error", problem.get())
        } finally {
            instrumentation.runOnMainSync {
                player?.clearVideoSurface()
                player?.release()
                surface?.release()
                texture?.release()
            }
            clip.delete()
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

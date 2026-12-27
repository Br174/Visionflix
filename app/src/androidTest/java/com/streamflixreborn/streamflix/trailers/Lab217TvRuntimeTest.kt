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

    @Test fun movieAudioGuardRestoresVolumeOnLocalSourceTransition() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val clip = java.io.File.createTempFile("movie-guard-video-", ".mp4", context.cacheDir)
        val audio = java.io.File.createTempFile("movie-guard-audio-", ".m4a", context.cacheDir)
        instrumentation.context.assets.open("lab217-synthetic-preview.mp4").use { input ->
            clip.outputStream().use { input.copyTo(it) }
        }
        instrumentation.context.assets.open("lab218-synthetic-audio.m4a").use { input ->
            audio.outputStream().use { input.copyTo(it) }
        }
        val guard = com.streamflixreborn.streamflix.fragments.player.ItalianMoviePlayback()
        val failure = AtomicReference<PlaybackException?>()
        var player: ExoPlayer? = null
        var texture: android.graphics.SurfaceTexture? = null
        var surface: android.view.Surface? = null
        try {
            instrumentation.runOnMainSync {
                texture = android.graphics.SurfaceTexture(false).apply { setDefaultBufferSize(320,180) }
                surface = android.view.Surface(requireNotNull(texture))
                player = ExoPlayer.Builder(context).build().apply {
                    volume = 0.65f
                    setVideoSurface(surface)
                }
            }
            repeat(2) {
                val ready = CountDownLatch(1)
                val rendered = CountDownLatch(1)
                var listener: Player.Listener? = null
                instrumentation.runOnMainSync {
                    val exo = requireNotNull(player)
                    exo.pause()
                    guard.detach()
                    assertEquals(0.65f, exo.volume, 0.001f)
                    val factory = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(
                        androidx.media3.datasource.DefaultDataSource.Factory(context))
                    exo.setMediaSource(androidx.media3.exoplayer.source.MergingMediaSource(true, true,
                        factory.createMediaSource(MediaItem.fromUri(android.net.Uri.fromFile(clip))),
                        factory.createMediaSource(MediaItem.fromUri(android.net.Uri.fromFile(audio)))))
                    guard.prepare(exo, context, movie = true, italianCatalogue = true)
                    assertEquals(0f, exo.volume, 0f)
                    listener = object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_READY) ready.countDown()
                        }
                        override fun onRenderedFirstFrame() { rendered.countDown() }
                        override fun onPlayerError(error: PlaybackException) {
                            failure.set(error)
                            ready.countDown()
                            rendered.countDown()
                        }
                    }
                    exo.addListener(requireNotNull(listener))
                    exo.prepare()
                }
                assertTrue("Local movie test did not reach READY", ready.await(15, TimeUnit.SECONDS))
                assertNull(failure.get())
                instrumentation.runOnMainSync {
                    val exo = requireNotNull(player)
                    assertTrue(exo.currentTracks.groups.any { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO && it.isSelected })
                    assertEquals("Guard must restore the prior volume after track verification", 0.65f, exo.volume, 0.001f)
                    exo.play()
                }
                assertTrue("Local movie did not render after source transition", rendered.await(15, TimeUnit.SECONDS))
                assertNull(failure.get())
                instrumentation.runOnMainSync {
                    requireNotNull(player).removeListener(requireNotNull(listener))
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                guard.detach()
                player?.clearVideoSurface()
                player?.release()
                surface?.release()
                texture?.release()
            }
            clip.delete()
            audio.delete()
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

package com.streamflixreborn.streamflix.trailers

import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.SystemClock
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamflixreborn.streamflix.fragments.player.ItalianMoviePlayback
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Local synthetic pixels and silence only. No external catalogue or stream access. */
@RunWith(AndroidJUnit4::class)
class Lab220TvFilmDiagnosticTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync { block() }
    private fun awaitState(message: String, timeoutMs: Long = 15000L, check: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            var ready = false
            main { ready = check() }
            if (ready) return
            SystemClock.sleep(100)
        }
        fail(message)
    }
    private fun fixture(): File = File.createTempFile("lab220-long-movie-", ".mp4", context.cacheDir).apply {
        instrumentation.context.assets.open("lab218-synthetic-long.mp4").use { input ->
            outputStream().use { input.copyTo(it) }
        }
    }

    @Test fun fullMovieAdvancesPausesResumesAndSeeksWithAllowedUnknownAudio() {
        val clip = fixture()
        val guard = ItalianMoviePlayback()
        val problem = AtomicReference<PlaybackException?>()
        val firstFrame = CountDownLatch(1)
        var player: ExoPlayer? = null
        var texture: SurfaceTexture? = null
        var surface: Surface? = null
        try {
            main {
                texture = SurfaceTexture(false).apply { setDefaultBufferSize(480, 270) }
                surface = Surface(requireNotNull(texture))
                player = ExoPlayer.Builder(context).build().apply {
                    volume = 0.65f
                    setVideoSurface(surface)
                    addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() { firstFrame.countDown() }
                        override fun onPlayerError(error: PlaybackException) {
                            problem.set(error)
                            firstFrame.countDown()
                        }
                    })
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(clip)))
                    guard.prepare(this, context, movie = true, italianCatalogue = true)
                    prepare()
                    play()
                }
            }
            assertTrue("No video frame rendered", firstFrame.await(15, TimeUnit.SECONDS))
            assertNull(problem.get())
            val exo = requireNotNull(player)
            awaitState("Film did not advance five seconds") { exo.isPlaying && exo.currentPosition >= 5000L }
            var pausedAt = 0L
            main {
                assertTrue(exo.currentTracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected })
                assertEquals(0.65f, exo.volume, 0.001f)
                exo.pause()
                pausedAt = exo.currentPosition
            }
            SystemClock.sleep(650)
            main {
                assertFalse(exo.isPlaying)
                assertTrue("Paused film unexpectedly advanced", kotlin.math.abs(exo.currentPosition - pausedAt) < 400L)
                exo.play()
            }
            awaitState("Film did not resume") { exo.isPlaying && exo.currentPosition >= pausedAt + 1000L }
            main { exo.seekTo(12000L) }
            awaitState("Playback did not continue after seek") { exo.isPlaying && exo.currentPosition >= 13000L }
            assertNull(problem.get())
        } finally {
            main { guard.detach(); player?.clearVideoSurface(); player?.release(); surface?.release(); texture?.release() }
            clip.delete()
        }
    }

    @Test fun realLocalSourceErrorIsReportedAndValidSourceCanRenderAfterward() {
        val clip = fixture()
        val missing = File(context.cacheDir, "lab220-missing-${System.nanoTime()}.mp4")
        assertFalse(missing.exists())
        val guard = ItalianMoviePlayback()
        val failed = CountDownLatch(1)
        val rendered = CountDownLatch(1)
        val error = AtomicReference<PlaybackException?>()
        var player: ExoPlayer? = null
        var texture: SurfaceTexture? = null
        var surface: Surface? = null
        try {
            main {
                texture = SurfaceTexture(false).apply { setDefaultBufferSize(480, 270) }
                surface = Surface(requireNotNull(texture))
                player = ExoPlayer.Builder(context).build().apply {
                    volume = 0.65f
                    setVideoSurface(surface)
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(missing)))
                    addListener(object : Player.Listener {
                        override fun onPlayerError(problem: PlaybackException) { error.set(problem); failed.countDown() }
                    })
                    guard.prepare(this, context, movie = true, italianCatalogue = true)
                    prepare()
                    play()
                }
            }
            assertTrue("Missing file did not produce a player error", failed.await(15, TimeUnit.SECONDS))
            assertNotNull(error.get())
            val exo = requireNotNull(player)
            val secondError = AtomicReference<PlaybackException?>()
            main {
                exo.pause()
                guard.detach()
                assertEquals(0.65f, exo.volume, 0.001f)
                exo.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { rendered.countDown() }
                    override fun onPlayerError(problem: PlaybackException) {
                        secondError.set(problem)
                        rendered.countDown()
                    }
                })
                exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(clip)))
                guard.prepare(exo, context, movie = true, italianCatalogue = true)
                exo.prepare()
                exo.play()
            }
            assertTrue("Replacement source did not render", rendered.await(15, TimeUnit.SECONDS))
            assertNull(secondError.get())
            awaitState("Replacement source did not advance") { exo.isPlaying && exo.currentPosition >= 3000L }
            main { assertEquals(0.65f, exo.volume, 0.001f) }
        } finally {
            main { guard.detach(); player?.clearVideoSurface(); player?.release(); surface?.release(); texture?.release() }
            clip.delete()
        }
    }
}

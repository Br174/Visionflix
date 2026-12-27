package com.streamflixreborn.streamflix.trailers

import android.content.Context
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.SystemClock
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionParameters
import java.lang.reflect.Proxy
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

/** Local synthetic pixels and diagnostic audio tone only. No external catalogue or stream access. */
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
        val audioAdvancing = CountDownLatch(1)
        val sinkFailure = AtomicReference<Exception?>()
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
                    setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                    addAnalyticsListener(object : AnalyticsListener {
                        override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) { audioAdvancing.countDown() }
                        override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) { sinkFailure.set(audioSinkError); android.util.Log.e("VisionAudioDiagnostic", "Audio sink error", audioSinkError) }
                    })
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
            assertTrue("Actual audio renderer did not report advancing output", audioAdvancing.await(15, TimeUnit.SECONDS))
            assertNull("Audio sink reported an error", sinkFailure.get())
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
            assertNull("Audio sink reported an error during playback", sinkFailure.get())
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

    /**
     * The catalogue in this test is a synthetic, known eligible source. The controller
     * has requested Italian, but the platform now reports that that track disappeared
     * and still has an English track selected plus an eligible unknown-language track.
     * The real controller must not stop video before attempting that available track.
     */
    @Test fun eligibleUnknownAudioIsTriedWhenPreferredTrackDisappears() {
        main {
            var parameters = TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT
            var volume = 0.65f
            var stopped = 0
            var unavailable = 0
            val player = Proxy.newProxyInstance(Player::class.java.classLoader,
                arrayOf(Player::class.java)) { _, method, args ->
                when (method.name) {
                    "addListener", "removeListener", "pause" -> null
                    "stop" -> { stopped++; null }
                    "getPlaybackState" -> Player.STATE_READY
                    "getCurrentPosition" -> 0L
                    "getVolume" -> volume
                    "setVolume" -> { volume = args!![0] as Float; null }
                    "getTrackSelectionParameters" -> parameters
                    "setTrackSelectionParameters" -> { parameters = args!![0] as TrackSelectionParameters; null }
                    else -> error("Unexpected Player call in controlled renderer callback: ${method.name}")
                }
            } as Player
            fun audio(id: String, language: String?) = TrackGroup(id, Format.Builder()
                .setId(id).setSampleMimeType("audio/mp4a-latm").setLanguage(language).setChannelCount(2).setSampleRate(48000).build())
            val english = audio("english", "eng")
            val italian = audio("italian", "ita")
            val unknown = audio("unknown", null)
            fun group(track: TrackGroup, selected: Boolean) = Tracks.Group(track, false,
                intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(selected))
            val guard = ItalianMoviePlayback().apply { onUnavailable = { unavailable++; true } }
            try {
                guard.prepare(player, context, movie = true, italianCatalogue = true)
                guard.onTracksChanged(Tracks(listOf(group(english, true), group(italian, false), group(unknown, false))))
                assertTrue("Italian should be requested first", parameters.overrides.containsKey(italian))
                guard.onTracksChanged(Tracks(listOf(group(english, true), group(unknown, false))))
                assertEquals("Do not stop the whole film while a permissible unknown audio track remains untried", 0, stopped)
                assertEquals(0, unavailable)
                assertTrue("Request the permissible unknown track", parameters.overrides.containsKey(unknown))
                guard.onTracksChanged(Tracks(listOf(group(english, false), group(unknown, true))))
                assertEquals(0.65f, volume, 0.001f)
            } finally { guard.detach() }
        }
    }

    /** Inject a real Media3 audio-sink configuration failure into the local player.
     * This exercises the 5001 error path, not physical TV hardware or a remote source. */
    @Test fun audioTrackInitFailureIsReportedAndRecreationRendersLocalFilm() {
        val clip = fixture()
        val guard = ItalianMoviePlayback()
        val failed = CountDownLatch(1)
        val frame = CountDownLatch(1)
        val audio = CountDownLatch(1)
        val originalError = AtomicReference<PlaybackException?>()
        val retryError = AtomicReference<PlaybackException?>()
        var player: ExoPlayer? = null
        var texture: SurfaceTexture? = null
        var surface: Surface? = null
        var resume = 0L
        try {
            main {
                texture = SurfaceTexture(false).apply { setDefaultBufferSize(480, 270) }
                surface = Surface(requireNotNull(texture))
                val faultRenderer = object : DefaultRenderersFactory(context) {
                    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean,
                        enableAudioTrackPlaybackParams: Boolean): AudioSink {
                        val real = requireNotNull(super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams))
                        return object : ForwardingAudioSink(real) {
                            override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
                                throw AudioSink.ConfigurationException("Controlled audio output configuration failure", inputFormat)
                            }
                        }
                    }
                }
                player = ExoPlayer.Builder(context, faultRenderer).build().apply {
                    setVideoSurface(surface)
                    setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                    addListener(object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            originalError.set(error)
                            failed.countDown()
                        }
                    })
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(clip)))
                    guard.prepare(this, context, movie = true, italianCatalogue = true)
                    prepare()
                    play()
                }
            }
            assertTrue("The injected sink failure never reached the player", failed.await(15, TimeUnit.SECONDS))
            assertEquals(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, originalError.get()?.errorCode)
            main {
                val previous = requireNotNull(player)
                resume = previous.currentPosition.coerceAtLeast(0)
                guard.detach()
                previous.clearVideoSurface()
                previous.release()
                player = ExoPlayer.Builder(context).build().apply {
                    setVideoSurface(surface)
                    setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                    addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() { frame.countDown() }
                        override fun onPlayerError(error: PlaybackException) { retryError.set(error) }
                    })
                    addAnalyticsListener(object : AnalyticsListener {
                        override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
                            audio.countDown()
                        }
                    })
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(clip)), resume)
                    guard.prepare(this, context, movie = true, italianCatalogue = true)
                    prepare()
                    play()
                }
            }
            assertTrue("Recreated player did not render video", frame.await(15, TimeUnit.SECONDS))
            assertTrue("Recreated player did not advance audio", audio.await(15, TimeUnit.SECONDS))
            awaitState("Recreated player did not continue the film") {
                requireNotNull(player).isPlaying && requireNotNull(player).currentPosition >= resume + 3000L
            }
            assertNull(retryError.get())
        } finally {
            main { guard.detach(); player?.clearVideoSurface(); player?.release(); surface?.release(); texture?.release() }
            clip.delete()
        }
    }
}

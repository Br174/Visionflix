package com.streamflixreborn.streamflix.fragments.player

import android.content.Context
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import com.streamflixreborn.streamflix.fragments.search.SearchFilterPersistence
import com.streamflixreborn.streamflix.providers.AdvancedSearchFilters
import com.streamflixreborn.streamflix.utils.Lab186AudioEvidencePolicy

internal class ItalianMoviePlayback : Player.Listener {
    var onUnavailable: ((Long) -> Boolean)? = null
    var onConfirmedItalian: (() -> Unit)? = null
    private var context: Context? = null
    private var active = false
    private var allowUnknown = false
    private var moviePlayback = false
    private var rejected = false
    private var evidenceReported = false
    // Track requests are specific to a media item: exhausting one language must
    // not mark other supported candidates as already attempted.
    private val attempted = mutableSetOf<Pair<TrackGroup, Int>>()
    private var originalVolume = 1f
    private var muted = false
    private var attached: Player? = null

    fun prepare(player: Player, ctx: Context, movie: Boolean, italianCatalogue: Boolean = false) {
        if (attached !== player) {
            detach()
            attached = player
            player.addListener(this)
            muted = false
        }
        context = ctx.applicationContext
        moviePlayback = movie
        allowUnknown = movie && italianCatalogue
        active = movie && (allowUnknown || enabled(ctx))
        attempted.clear()
        rejected = false
        evidenceReported = false
        if (!active) {
            if (muted) player.volume = originalVolume
            muted = false
            return
        }
        if (!muted) originalVolume = player.volume
        player.volume = 0f
        muted = true
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).setPreferredAudioLanguages("it","ita").build()
    }

    // Do not retain a released player or let stale callbacks affect the next one.
    fun detach() {
        val player = attached
        attached = null
        if (player != null) {
            runCatching { player.removeListener(this) }
            if (muted) runCatching { player.volume = originalVolume }
        }
        muted = false
        active = false
        moviePlayback = false
        attempted.clear()
        rejected = false
    }

    override fun onTracksChanged(tracks: Tracks) {
        val player = attached ?: return
        if (!moviePlayback || rejected) return
        // TV may deliver transitional track events while replacing/rebuffering a media item.
        // Stay muted; the READY callback evaluates the current media tracks once available.
        if (com.streamflixreborn.streamflix.BuildConfig.APP_LAYOUT == "tv" &&
            player.playbackState != Player.STATE_READY) return
        val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (groups.isEmpty() && player.playbackState != Player.STATE_READY) return
        fun evidence(group: Tracks.Group, index: Int) = group.getTrackFormat(index).let {
            Lab186AudioEvidencePolicy.trackEvidence(it.language, it.label)
        }
        val selected = groups.flatMap { group -> (0 until group.length).filter { group.isTrackSelected(it) }.map { evidence(group,it) } }
        if (selected.isNotEmpty() && selected.all { it == Lab186AudioEvidencePolicy.Evidence.ITALIAN }) {
            if (!evidenceReported) {
                evidenceReported = true
                onConfirmedItalian?.invoke()
            }
            if (muted) player.volume = originalVolume
            muted = false
            attempted.clear()
            return
        }
        if (!active) return
        if (selected.isEmpty() && player.playbackState != Player.STATE_READY) return
        if (!muted) originalVolume = player.volume
        player.volume = 0f
        muted = true
        fun requestUntriedTrack(wanted: Lab186AudioEvidencePolicy.Evidence): Boolean {
            for (group in groups) {
                val index = (0 until group.length).firstOrNull {
                    group.isTrackSupported(it) && evidence(group,it) == wanted &&
                        (group.mediaTrackGroup to it) !in attempted
                } ?: continue
                attempted.add(group.mediaTrackGroup to index)
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup,listOf(index))).build()
                return true
            }
            return false
        }
        if (requestUntriedTrack(Lab186AudioEvidencePolicy.Evidence.ITALIAN)) return
        if (allowUnknown) {
            val unknown = Lab186AudioEvidencePolicy.Evidence.UNKNOWN
            // The currently selected unknown track is permissible only because
            // the immutable catalogue origin was already verified Italian.
            if (selected.isEmpty() || selected.all { it == unknown }) {
                if (muted) player.volume = originalVolume
                muted = false
                attempted.clear()
                return
            }
            if (requestUntriedTrack(unknown)) return
        }
        rejected = true
        val resumePositionMs = player.currentPosition.coerceAtLeast(0L)
        player.pause()
        player.stop()
        if (onUnavailable?.invoke(resumePositionMs) == true) return
        context?.let { Toast.makeText(it,"Audio italiano non confermato. Provi un altro server.",Toast.LENGTH_LONG).show() }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY) attached?.let { onTracksChanged(it.currentTracks) }
    }

    companion object {
        fun enabled(ctx: Context) = com.streamflixreborn.streamflix.BuildConfig.APP_LAYOUT == "tv" ||
            SearchFilterPersistence.load(ctx).italian == AdvancedSearchFilters.ItalianFilter.YES
    }
}

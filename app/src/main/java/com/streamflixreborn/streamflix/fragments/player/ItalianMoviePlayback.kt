package com.streamflixreborn.streamflix.fragments.player

import android.content.Context
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import com.streamflixreborn.streamflix.fragments.search.SearchFilterPersistence
import com.streamflixreborn.streamflix.providers.AdvancedSearchFilters
import com.streamflixreborn.streamflix.utils.Lab186AudioEvidencePolicy

internal class ItalianMoviePlayback : Player.Listener {
    var onUnavailable: ((Long) -> Boolean)? = null
    var onConfirmedItalian: (() -> Unit)? = null
    private var context: Context? = null
    private var active = false
    private var moviePlayback = false
    private var rejected = false
    private var evidenceReported = false
    private var attempted = false
    private var originalVolume = 1f
    private var muted = false
    private var attached: Player? = null

    fun prepare(player: Player, ctx: Context, movie: Boolean) {
        if (attached !== player) {
            attached = player
            player.addListener(this)
            muted = false
        }
        context = ctx.applicationContext
        moviePlayback = movie
        active = movie && enabled(ctx)
        attempted = false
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

    override fun onTracksChanged(tracks: Tracks) {
        val player = attached ?: return
        if (!moviePlayback || rejected) return
        val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (groups.isEmpty() && tracks.groups.isEmpty()) return
        fun itTrack(group: Tracks.Group, index: Int) =
            Lab186AudioEvidencePolicy.classifyAudioLanguages(listOf(group.getTrackFormat(index).language)) ==
                Lab186AudioEvidencePolicy.Evidence.ITALIAN
        val selected = groups.flatMap { group -> (0 until group.length).filter { group.isTrackSelected(it) }.map { itTrack(group,it) } }
        if (selected.isNotEmpty() && selected.all { it }) {
            if (!evidenceReported) {
                evidenceReported = true
                onConfirmedItalian?.invoke()
            }
            if (muted) player.volume = originalVolume
            muted = false
            attempted = false
            return
        }
        if (!active) return
        if (!muted) originalVolume = player.volume
        player.volume = 0f
        muted = true
        if (!attempted) for (group in groups) {
            val index = (0 until group.length).firstOrNull { group.isTrackSupported(it) && itTrack(group,it) } ?: continue
            attempted = true
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup,listOf(index))).build()
            return
        }
        rejected = true
        val resumePositionMs = player.currentPosition.coerceAtLeast(0L)
        player.pause()
        player.stop()
        if (onUnavailable?.invoke(resumePositionMs) == true) return
        context?.let { Toast.makeText(it,"Audio italiano non confermato. Provi un altro server.",Toast.LENGTH_LONG).show() }
    }

    companion object {
        fun enabled(ctx: Context) = SearchFilterPersistence.load(ctx).italian == AdvancedSearchFilters.ItalianFilter.YES
    }
}

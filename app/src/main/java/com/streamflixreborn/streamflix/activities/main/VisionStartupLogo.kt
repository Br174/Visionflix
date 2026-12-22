package com.streamflixreborn.streamflix.activities.main

import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator

/** Existing brand over a uniform black background; no navigation or blocking startup logic. */
internal object VisionStartupLogo {
    fun play(overlay: View, logo: View, firstCreation: Boolean) {
        if (!firstCreation) {
            overlay.visibility = View.GONE
            return
        }
        overlay.visibility = View.VISIBLE
        overlay.alpha = 1f
        logo.alpha = 0.15f
        logo.scaleX = 0.88f
        logo.scaleY = 0.88f
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .setDuration(320L)
            .withEndAction {
                overlay.animate().alpha(0f).setStartDelay(180L).setDuration(320L)
                    .withEndAction { overlay.visibility = View.GONE }
                    .start()
            }.start()
    }
}

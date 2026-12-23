package com.streamflixreborn.streamflix.trailers

import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Lab218TvLivePreviewTest {
    // Public, CC BY 3.0 official Sintel trailer (© Blender Foundation | www.sintel.org).
    // Only the test fixture selects this source; no change to the production source catalog.
    // These are actual FocusTrailerPreview paths, not replacements with a standalone player.
    @Test fun liveNativePosterExpandsThreeCardsAndRestoresOnFocusChange() =
        liveNativePreview(false)

    @Test fun liveNativeFeaturedRendersAndRestoresOnFocusChange() =
        liveNativePreview(true)

    private fun liveNativePreview(featured: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val policy = com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy
        val scenario = androidx.test.core.app.ActivityScenario.launch(
            com.streamflixreborn.streamflix.activities.main.MainTvActivity::class.java)
        var host: androidx.constraintlayout.widget.ConstraintLayout? = null
        lateinit var row: androidx.recyclerview.widget.RecyclerView
        lateinit var root: androidx.constraintlayout.widget.ConstraintLayout
        lateinit var preview: com.streamflixreborn.streamflix.utils.FocusTrailerPreview
        var cleanupPreview: com.streamflixreborn.streamflix.utils.FocusTrailerPreview? = null
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(instrumentation.targetContext)
        val keys = listOf(policy.ENABLED, policy.DELAY, policy.AUDIO, "VISION_NATIVE_TRAILER")
        val previous = prefs.all.filterKeys { it in keys }
        fun awaitState(message: String, timeout: Long, predicate: () -> Boolean) {
            val end = android.os.SystemClock.elapsedRealtime() + timeout
            do {
                var ready = false
                scenario.onActivity { ready = predicate() }
                if (ready) return
                android.os.SystemClock.sleep(100)
            } while (android.os.SystemClock.elapsedRealtime() < end)
            fail(message)
        }
        fun field(name: String): Any? =
            preview.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(preview)
        try {
            prefs.edit().putBoolean(policy.ENABLED, true).putInt(policy.DELAY, 1000)
                .putBoolean(policy.AUDIO, false).putBoolean("VISION_NATIVE_TRAILER", true).commit()
            scenario.onActivity { activity ->
                fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()
                val layout = androidx.constraintlayout.widget.ConstraintLayout(activity)
                host = layout
                layout.setBackgroundColor(android.graphics.Color.BLACK)
                row = androidx.recyclerview.widget.RecyclerView(activity).apply {
                    id = com.streamflixreborn.streamflix.R.id.vgv_search_safe
                    layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
                        activity, androidx.recyclerview.widget.RecyclerView.HORIZONTAL, false)
                    itemAnimator = null
                    adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<
                        androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
                        override fun getItemCount() = 6
                        override fun onCreateViewHolder(parent: android.view.ViewGroup, type: Int):
                            androidx.recyclerview.widget.RecyclerView.ViewHolder {
                            val card = androidx.constraintlayout.widget.ConstraintLayout(activity).apply {
                                layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(
                                    dp(if (featured) 260 else 100), dp(240))
                                isFocusable = true
                                isFocusableInTouchMode = true
                            }
                            val poster = android.widget.ImageView(activity).apply {
                                id = android.view.View.generateViewId()
                                setImageDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLUE))
                                isFocusable = false
                            }
                            card.addView(poster, androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(
                                0, 0).apply {
                                startToStart = 0; endToEnd = 0; topToTop = 0; bottomToBottom = 0
                            })
                            return object : androidx.recyclerview.widget.RecyclerView.ViewHolder(card) {}
                        }
                        override fun onBindViewHolder(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder, pos: Int) {}
                    }
                }
                layout.addView(row, androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(0, dp(260)).apply {
                    startToStart = 0; endToEnd = 0; topToTop = 0
                })
                activity.addContentView(layout, android.view.ViewGroup.LayoutParams(-1,-1))
            }
            awaitState("Fixture has no laid-out and focused window", 12000) {
                val card = row.findViewHolderForAdapterPosition(0)?.itemView
                card != null && card.width > 0 && card.hasWindowFocus()
            }
            scenario.onActivity {
                root = row.findViewHolderForAdapterPosition(0)!!.itemView as androidx.constraintlayout.widget.ConstraintLayout
                val poster = root.getChildAt(0) as android.widget.ImageView
                preview = com.streamflixreborn.streamflix.utils.FocusTrailerPreview(
                    root, poster, fixedGrid = !featured, featured = featured)
                cleanupPreview = preview
                root.setOnFocusChangeListener { _, focused -> preview.onFocus(focused) }
                preview.bindCandidates("licensed-sintel-test", true) { listOf("HOfdboHvshg") }
                assertTrue("Fixture card could not obtain focus", root.requestFocus())
                preview.onFocus(true)
            }
            if (!featured) awaitState("Poster never expanded to three cards", 11000) {
                val frame = field("frame") as? android.widget.FrameLayout
                frame != null && frame.width == 3 * root.width
            }
            awaitState("No native rendered frame in actual preview; inspect VisionNativePreview logs", 30000) {
                val exo = field("nativePlayer") as? ExoPlayer
                val texture = field("nativeTexture") as? android.view.TextureView
                exo != null && texture?.isAvailable == true && field("nativeStartup") == null &&
                    exo.isPlaying && exo.currentPosition > 0 && field("player") == null
            }
            scenario.onActivity {
                val next = row.findViewHolderForAdapterPosition(1)!!.itemView
                assertTrue("Fixture could not move focus", next.requestFocus())
            }
            awaitState("Native preview did not cancel and restore after focus moved", 5000) {
                !preview.isShowing && field("nativePlayer") == null && root.alpha == 1f
            }
        } finally {
            scenario.onActivity {
                cleanupPreview?.stop(false)
                host?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
            }
            scenario.close()
            val edit = prefs.edit()
            keys.forEach { key ->
                when (val value = previous[key]) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    else -> edit.remove(key)
                }
            }
            edit.commit()
        }
    }
}

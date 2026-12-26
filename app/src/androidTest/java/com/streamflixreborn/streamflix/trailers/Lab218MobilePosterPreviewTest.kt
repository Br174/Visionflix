package com.streamflixreborn.streamflix.trailers

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamflixreborn.streamflix.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Lab218MobilePosterPreviewTest {
    private fun assertOverlay(layout: Int, posterId: Int) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val ctx = ContextThemeWrapper(instrumentation.targetContext, R.style.AppTheme_Mobile)
            val root = LayoutInflater.from(ctx).inflate(layout, FrameLayout(ctx), false)
            val poster = root.findViewById<View>(posterId)
            val id = ctx.resources.getIdentifier("btn_poster_trailer", "id", ctx.packageName)
            assertNotEquals("Soluzione 3 button must exist in the actual mobile item layout", 0, id)
            val button = root.findViewById<View>(id)
            assertNotNull("Actual mobile poster must contain its independent trailer control", button)
            val d = ctx.resources.displayMetrics.density
            val width = (120*d).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((360*d).toInt(), View.MeasureSpec.AT_MOST))
            root.layout(0,0,root.measuredWidth,root.measuredHeight)
            assertTrue("Poster geometry must remain positive", poster.width > 0 && poster.height > 0)
            assertTrue("Overlay entirely inside the poster", button.left >= poster.left && button.right <= poster.right &&
                button.top >= poster.top && button.bottom <= poster.bottom)
            assertTrue("Overlay in the upper right", button.right >= poster.right - (12*d).toInt() &&
                button.top <= poster.top + (12*d).toInt())
            assertTrue("Accessible independent control", button.isClickable && !button.contentDescription.isNullOrBlank())
        }
    }

    @Test fun filmRowHasTopRightTrailerButton() = assertOverlay(R.layout.item_movie_mobile,R.id.iv_movie_poster)
    @Test fun filmGridHasTopRightTrailerButton() = assertOverlay(R.layout.item_movie_grid_mobile,R.id.iv_movie_poster)
    @Test fun seriesRowHasTopRightTrailerButton() = assertOverlay(R.layout.item_tv_show_mobile,R.id.iv_tv_show_poster)
    @Test fun seriesGridHasTopRightTrailerButton() = assertOverlay(R.layout.item_tv_show_grid_mobile,R.id.iv_tv_show_poster)

    @Test fun explicitTapPlaysSyntheticFramesAndClosesWithoutChangingCardGeometry() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
        val appPrefs = app.getSharedPreferences(app.packageName+".preferences",android.content.Context.MODE_PRIVATE)
        val previousProvider = appPrefs.getString("CURRENT_PROVIDER",null)
        val previousUpdate = if (appPrefs.contains("UPDATE_CHECK_ENABLED")) appPrefs.getBoolean("UPDATE_CHECK_ENABLED",true) else null
        val oldNative = prefs.getBoolean("VISION_NATIVE_TRAILER",false)
        val oldEnabled = prefs.getBoolean(com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy.ENABLED,true)
        val clip = java.io.File(app.cacheDir,"mobile-overlay-local-synthetic.mp4")
        instrumentation.context.assets.open("lab218-synthetic-long.mp4").use { input -> clip.outputStream().use { input.copyTo(it) } }
        appPrefs.edit().remove("CURRENT_PROVIDER").putBoolean("UPDATE_CHECK_ENABLED",false).commit()
        prefs.edit().putBoolean("VISION_NATIVE_TRAILER",true)
            .putBoolean(com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy.ENABLED,true).commit()
        val scenario = androidx.test.core.app.ActivityScenario.launch(
            com.streamflixreborn.streamflix.activities.main.MainMobileActivity::class.java)
        try {
            lateinit var first: com.streamflixreborn.streamflix.utils.MobilePosterTrailer
            lateinit var second: com.streamflixreborn.streamflix.utils.MobilePosterTrailer
            lateinit var firstRoot: View
            lateinit var secondRoot: View
            lateinit var firstButton: android.widget.ImageButton
            lateinit var secondButton: android.widget.ImageButton
            var normalClicks = 0
            var width = 0
            var height = 0
            scenario.onActivity { activity ->
                val host = FrameLayout(activity)
                activity.setContentView(host)
                val row = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
                host.addView(row,FrameLayout.LayoutParams(-1,-2))
                val inflater = LayoutInflater.from(activity)
                firstRoot = inflater.inflate(R.layout.item_movie_grid_mobile,row,false)
                secondRoot = inflater.inflate(R.layout.item_tv_show_grid_mobile,row,false)
                row.addView(firstRoot,android.widget.LinearLayout.LayoutParams(0,-2,1f))
                row.addView(secondRoot,android.widget.LinearLayout.LayoutParams(0,-2,1f))
                firstButton = firstRoot.findViewById(R.id.btn_poster_trailer)
                secondButton = secondRoot.findViewById(R.id.btn_poster_trailer)
                val media = { android.net.Uri.fromFile(clip) }
                first = com.streamflixreborn.streamflix.utils.MobilePosterTrailer(
                    firstRoot,firstRoot.findViewById(R.id.iv_movie_poster),firstButton,media)
                second = com.streamflixreborn.streamflix.utils.MobilePosterTrailer(
                    secondRoot,secondRoot.findViewById(R.id.iv_tv_show_poster),secondButton,media)
                first.bind(true,null) { emptyList() }
                second.bind(true,null) { emptyList() }
                firstRoot.setOnClickListener {
                    com.streamflixreborn.streamflix.utils.MobilePosterTrailer.stopActive()
                    normalClicks++
                }
            }
            fun waitFor(condition: () -> Boolean) {
                val deadline = android.os.SystemClock.elapsedRealtime()+12000
                while (android.os.SystemClock.elapsedRealtime()<deadline) {
                    var ok = false
                    scenario.onActivity { ok=condition() }
                    if(ok) return
                    Thread.sleep(100)
                }
                fail("Timed out waiting for actual mobile preview progress")
            }
            waitFor { firstRoot.hasWindowFocus() && firstRoot.width>0 && secondRoot.width>0 }
            scenario.onActivity {
                width=firstRoot.width; height=firstRoot.height
                assertFalse(first.open); assertFalse(second.open)
                firstButton.performClick()
                assertEquals(0,normalClicks)
                assertTrue(first.open)
                assertEquals(it.getString(R.string.mobile_poster_trailer_close),firstButton.contentDescription)
            }
            waitFor { first.rendered && first.playing && first.position>650 }
            scenario.onActivity {
                assertEquals(width,firstRoot.width); assertEquals(height,firstRoot.height)
                secondButton.performClick()
                assertFalse(first.open); assertTrue(second.open)
            }
            waitFor { second.rendered && second.playing && second.position>650 }
            scenario.onActivity {
                val content=it.findViewById<FrameLayout>(android.R.id.content)
                val expanded=content.getChildAt(content.childCount-1) as FrameLayout
                val visibleClose=expanded.getChildAt(expanded.childCount-1) as android.widget.ImageButton
                assertEquals(it.getString(R.string.mobile_poster_trailer_close),visibleClose.contentDescription)
                assertTrue(visibleClose.performClick())
                assertFalse(second.open)
                assertEquals(it.getString(R.string.mobile_poster_trailer_play),secondButton.contentDescription)
                firstButton.performClick()
                firstRoot.performClick()
                assertEquals(1,normalClicks)
                assertFalse(first.open)
                firstButton.performClick()
                first.bind(true,null) { emptyList() }
                assertFalse(first.open)
                secondButton.performClick()
                assertTrue(second.open)
            }
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
            scenario.onActivity { assertFalse(second.open) }
        } finally {
            scenario.close()
            clip.delete()
            prefs.edit().putBoolean("VISION_NATIVE_TRAILER",oldNative)
                .putBoolean(com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy.ENABLED,oldEnabled).commit()
            val edit=appPrefs.edit()
            previousProvider?.let { edit.putString("CURRENT_PROVIDER",it) } ?: edit.remove("CURRENT_PROVIDER")
            previousUpdate?.let { edit.putBoolean("UPDATE_CHECK_ENABLED",it) } ?: edit.remove("UPDATE_CHECK_ENABLED")
            edit.commit()
        }
    }

    @Test fun realViewHoldersKeepPosterNavigationSeparateFromTrailerControl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
        val appPrefs = app.getSharedPreferences(app.packageName+".preferences",android.content.Context.MODE_PRIVATE)
        val priorProvider = appPrefs.getString("CURRENT_PROVIDER",null)
        val priorUpdate = if (appPrefs.contains("UPDATE_CHECK_ENABLED")) appPrefs.getBoolean("UPDATE_CHECK_ENABLED",true) else null
        // The real ViewHolders observe a Room database scoped to the current provider.
        // Launch without a catalogue, then select only a disposable TMDb namespace
        // directly in the offline test fixture. Restore exact preferences afterward.
        assertTrue(appPrefs.edit().remove("CURRENT_PROVIDER").putBoolean("UPDATE_CHECK_ENABLED",false).commit())
        val oldEnabled = prefs.getBoolean(com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy.ENABLED,true)
        prefs.edit().putBoolean(com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy.ENABLED,true).commit()
        val scenario = androidx.test.core.app.ActivityScenario.launch(
            com.streamflixreborn.streamflix.activities.main.MainMobileActivity::class.java)
        try {
            scenario.onActivity { activity ->
                val host = FrameLayout(activity)
                activity.setContentView(host)
                assertTrue(appPrefs.edit().putString("CURRENT_PROVIDER","TMDb (it-IT)").commit())
                assertEquals("TMDb (it-IT)",com.streamflixreborn.streamflix.utils.UserPreferences.currentProvider?.name)
                com.streamflixreborn.streamflix.database.AppDatabase.resetInstance()
                val movie = com.streamflixreborn.streamflix.databinding.ItemMovieGridMobileBinding.inflate(activity.layoutInflater,host,false)
                val series = com.streamflixreborn.streamflix.databinding.ItemTvShowGridMobileBinding.inflate(activity.layoutInflater,host,false)
                val movieHolder = com.streamflixreborn.streamflix.adapters.viewholders.MovieViewHolder(movie)
                val seriesHolder = com.streamflixreborn.streamflix.adapters.viewholders.TvShowViewHolder(series)
                var movies=0; var shows=0
                movieHolder.bind(com.streamflixreborn.streamflix.models.Movie(id="local-test-film",title="Film di prova"),
                    onMovieClick={ movies++ })
                seriesHolder.bind(com.streamflixreborn.streamflix.models.TvShow(id="local-test-series",title="Serie di prova"),
                    onTvShowClick={ shows++ })
                assertTrue(movie.btnPosterTrailer.isClickable)
                assertTrue(series.btnPosterTrailer.isClickable)
                assertEquals(View.VISIBLE,movie.btnPosterTrailer.visibility)
                assertEquals(View.VISIBLE,series.btnPosterTrailer.visibility)
                movie.btnPosterTrailer.performClick()
                series.btnPosterTrailer.performClick()
                assertEquals(0,movies); assertEquals(0,shows)
                movie.root.performClick(); series.root.performClick()
                assertEquals(1,movies); assertEquals(1,shows)
                movieHolder.setItemSelected(true)
                seriesHolder.setItemSelected(true)
                assertEquals(View.INVISIBLE,movie.btnPosterTrailer.visibility)
                assertEquals(View.INVISIBLE,series.btnPosterTrailer.visibility)
            }
        } finally {
            scenario.close()
            com.streamflixreborn.streamflix.database.AppDatabase.resetInstance()
            val edit=appPrefs.edit()
            priorProvider?.let { edit.putString("CURRENT_PROVIDER",it) } ?: edit.remove("CURRENT_PROVIDER")
            priorUpdate?.let { edit.putBoolean("UPDATE_CHECK_ENABLED",it) } ?: edit.remove("UPDATE_CHECK_ENABLED")
            assertTrue(edit.commit())
            prefs.edit().putBoolean(com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy.ENABLED,oldEnabled).commit()
        }
    }
}

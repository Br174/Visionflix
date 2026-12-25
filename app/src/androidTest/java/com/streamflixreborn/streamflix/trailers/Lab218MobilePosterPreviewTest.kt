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
}

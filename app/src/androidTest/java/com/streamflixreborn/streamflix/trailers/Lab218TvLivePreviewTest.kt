package com.streamflixreborn.streamflix.trailers

import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Lab218TvLivePreviewTest {
    private lateinit var fixturePrefs: android.content.SharedPreferences
    private var previousUpdateCheck: Boolean? = null
    private var previousProviderName: String? = null
    @org.junit.Before fun isolateLocalPlaybackFromUnrelatedHomeAndUpdateDialogs() {
        // Only on the disposable instrumentation device. Do not select or load a
        // catalogue while exercising synthetic local media in an isolated view.
        // Restore the exact preferences; no change to production security or focus rules.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fixturePrefs = context.getSharedPreferences(
            context.packageName + ".preferences", android.content.Context.MODE_PRIVATE)
        previousUpdateCheck = if (fixturePrefs.contains("UPDATE_CHECK_ENABLED"))
            fixturePrefs.getBoolean("UPDATE_CHECK_ENABLED", true) else null
        previousProviderName = fixturePrefs.getString("CURRENT_PROVIDER", null)
        check(fixturePrefs.edit().putBoolean("UPDATE_CHECK_ENABLED", false)
            .remove("CURRENT_PROVIDER").commit())
        assertNull("Local preview fixture must not load a remote catalogue",
            com.streamflixreborn.streamflix.utils.UserPreferences.currentProvider)
        // The signed local-only CI additionally removes external connectivity before launching the app.
        android.util.Log.i("VisionNativePreview", "local_fixture_no_catalogue=true")
    }
    @org.junit.After fun restoreFixturePreferences() {
        if (!::fixturePrefs.isInitialized) return
        val edit = fixturePrefs.edit()
        previousUpdateCheck?.let { edit.putBoolean("UPDATE_CHECK_ENABLED", it) }
            ?: edit.remove("UPDATE_CHECK_ENABLED")
        previousProviderName?.let { edit.putString("CURRENT_PROVIDER", it) }
            ?: edit.remove("CURRENT_PROVIDER")
        check(edit.commit())
    }
    // Public, CC BY 3.0 official Sintel trailer (© Blender Foundation | www.sintel.org).
    // Only the test fixture selects this source; no change to the production source catalog.
    // These are actual FocusTrailerPreview paths, not replacements with a standalone player.
    @Test fun liveNativePosterExpandsThreeCardsAndRestoresOnFocusChange() =
        exercisePreview(featured = false, live = true)

    @Test fun liveNativeFeaturedRendersAndRestoresOnFocusChange() =
        exercisePreview(featured = true, live = true)

    @Test fun localNativePosterExpandsThreeCardsAndRestores() =
        exercisePreview(featured = false, live = false, audioOnlyFirst = true)

    @Test fun localNativeHomeRowExpandsThreeCardsAndRestores() {
        // Mandatory existing Home regression now verifies every arrangement with
        // the same local video and continued playback after removing the poster.
        for (position in listOf(0, 3, 5)) {
            exercisePreview(featured = false, live = false, homeRow = true, homePosition = position, audioEnabled = position != 3)
        }
    }

    @Test fun localNativeFeaturedRendersAndRestores() =
        exercisePreview(featured = true, live = false)

    @Test fun localNativeUnavailableSourceRestoresPosterWithoutFallback() =
        exercisePreview(featured = false, live = false, unavailable = true)

    @Test fun nativePreviewDoesNotRemainFrozenAfterFirstFrame() =
        exercisePreview(featured = false, live = false, homeRow = true, forceStall = true)

    @Test fun localNativeVideoUsesAspectPreservingCrop() =
        exercisePreview(featured = false, live = false, homeRow = true, checkZoom = true)

    @Test fun expandedFormatActuallyAddsProportionalCrop() =
        exercisePreview(featured = false, live = false, homeRow = true, checkZoom = true, wideFormat = true)

    @Test fun localNativeBufferInterruptionResumesSamePlayer() =
        exercisePreview(featured = false, live = false, homeRow = true, throttle = true)

    @Test fun nativeFeaturedLayoutRaisesTextAndOverlapsFirstRow() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val scenario = androidx.test.core.app.ActivityScenario.launch(
            com.streamflixreborn.streamflix.activities.main.MainTvActivity::class.java)
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(instrumentation.targetContext)
        val previous = prefs.getBoolean("VISION_NATIVE_TRAILER",false)
        try {
            scenario.onActivity { activity ->
                val density = activity.resources.displayMetrics.density
                fun dp(n: Int) = (n*density).toInt()
                val parent = android.widget.FrameLayout(activity)
                val b = com.streamflixreborn.streamflix.databinding.ContentCategorySwiperTvBinding.inflate(activity.layoutInflater, parent, false)
                b.root.layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(-1,-2)
                b.tvCategoryTitle.text = "In evidenza"
                b.tvSwiperTitle.text = "Film di prova"
                b.tvSwiperOverview.text = "Trama di prova per il carosello."
                val holder = com.streamflixreborn.streamflix.adapters.viewholders.CategoryViewHolder(b)
                val method = holder.javaClass.getDeclaredMethod("layoutNativeFeatured", b.javaClass).apply { isAccessible = true }
                val next = com.streamflixreborn.streamflix.databinding.ItemCategoryTvBinding.inflate(activity.layoutInflater, parent, false)
                next.tvCategoryTitle.text = "Continua a guardare"
                val width = android.view.View.MeasureSpec.makeMeasureSpec(dp(960),android.view.View.MeasureSpec.EXACTLY)
                val height = android.view.View.MeasureSpec.makeMeasureSpec(dp(720),android.view.View.MeasureSpec.AT_MOST)
                fun layout(v: android.view.View) { v.measure(width,height); v.layout(0,0,v.measuredWidth,v.measuredHeight) }
                prefs.edit().putBoolean("VISION_NATIVE_TRAILER",false).commit()
                method.invoke(holder,b); layout(b.root)
                val referenceTitleTop = b.tvCategoryTitle.top
                val referenceButtonTop = b.btnSwiperWatchNow.top
                prefs.edit().putBoolean("VISION_NATIVE_TRAILER",true).commit()
                method.invoke(holder,b); layout(b.root); layout(next.root)
                val margin = (b.root.layoutParams as androidx.recyclerview.widget.RecyclerView.LayoutParams).bottomMargin
                val gap = activity.resources.getDimension(com.streamflixreborn.streamflix.R.dimen.home_spacing).toInt()*2
                val postersTop = b.root.height + margin + gap + next.hgvCategory.top
                android.util.Log.i("VisionNativePreview", "hero_geometry titleOld=$referenceTitleTop titleNew=" + b.tvCategoryTitle.top +
                    " watchOld=$referenceButtonTop watchNew=" + b.btnSwiperWatchNow.top + " watchBottom=" + b.btnSwiperWatchNow.bottom +
                    " heroBottom=" + b.ivSwiperFeatureArt.bottom + " postersTop=$postersTop rowMargin=$margin")
                assertTrue("Carousel title must move upward", b.tvCategoryTitle.top <= referenceTitleTop-dp(8))
                assertTrue("Watch button must move upward", b.btnSwiperWatchNow.top <= referenceButtonTop-dp(8))
                assertTrue("Hero should extend slightly behind the first poster row", b.ivSwiperFeatureArt.bottom >= postersTop + dp(4))
                assertTrue("Controls must remain above first posters", b.btnSwiperWatchNow.bottom < postersTop)
            }
        } finally {
            prefs.edit().putBoolean("VISION_NATIVE_TRAILER",previous).commit()
            scenario.close()
        }
    }

    @Test fun ownerCarouselLongTitleAndDescriptionNeverCoverFirstShelf() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val scenario = androidx.test.core.app.ActivityScenario.launch(
            com.streamflixreborn.streamflix.activities.main.MainTvActivity::class.java)
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(instrumentation.targetContext)
        val previous = prefs.getBoolean("VISION_NATIVE_TRAILER",false)
        try {
            prefs.edit().putBoolean("VISION_NATIVE_TRAILER",true).commit()
            scenario.onActivity { activity ->
                val density = activity.resources.displayMetrics.density
                fun dp(n:Int) = (n*density).toInt()
                val parent = android.widget.FrameLayout(activity)
                val b = com.streamflixreborn.streamflix.databinding.ContentCategorySwiperTvBinding.inflate(activity.layoutInflater, parent, false)
                b.root.layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(-1,-2)
                b.tvCategoryTitle.text = ""
                b.tvSwiperTitle.text = "Avventura: il mistero dell'ultimo orizzonte"
                b.tvSwiperQuality.text = "Film"
                b.tvSwiperReleased.text = "2026"
                b.tvSwiperRating.text = "7.6"
                val description = "Gli esploratori attraversano una città sospesa tra luce e oscurità, incontrano nuovi amici e affrontano una minaccia che mette in pericolo la loro casa. Una lunga avventura porterà tutti i protagonisti a scoprire che cosa si cela oltre l'ultimo orizzonte, in un mondo che nessuno ha mai visto prima."
                b.tvSwiperOverview.text = description
                b.llDotsIndicator.addView(android.view.View(activity), android.widget.LinearLayout.LayoutParams(dp(8),dp(8)))
                val holder = com.streamflixreborn.streamflix.adapters.viewholders.CategoryViewHolder(b)
                val method = holder.javaClass.getDeclaredMethod("layoutNativeFeatured", b.javaClass).apply { isAccessible = true }
                val next = com.streamflixreborn.streamflix.databinding.ItemCategoryTvBinding.inflate(activity.layoutInflater, parent, false)
                next.tvCategoryTitle.text = "Continua a guardare"
                val errors = mutableListOf<String>()
                for (widthDp in listOf(960, 720)) {
                    val width = android.view.View.MeasureSpec.makeMeasureSpec(dp(widthDp),android.view.View.MeasureSpec.EXACTLY)
                    val height = android.view.View.MeasureSpec.makeMeasureSpec(dp(720),android.view.View.MeasureSpec.AT_MOST)
                    fun layout(v:android.view.View) { v.measure(width,height);v.layout(0,0,v.measuredWidth,v.measuredHeight) }
                    method.invoke(holder,b);layout(b.root);layout(next.root)
                    val rowMargin = (b.root.layoutParams as androidx.recyclerview.widget.RecyclerView.LayoutParams).bottomMargin
                    val gap = activity.resources.getDimension(com.streamflixreborn.streamflix.R.dimen.home_spacing).toInt()*2
                    val shelfTitleTop = b.root.height + rowMargin + gap + next.tvCategoryTitle.top
                    val shelfPostersTop = b.root.height + rowMargin + gap + next.hgvCategory.top
                    val controlsBottom = maxOf(b.btnSwiperWatchNow.bottom,b.pbSwiperProgress.bottom,b.llDotsIndicator.bottom)
                    val overviewLayout = b.tvSwiperOverview.layout
                    val ellipsis = if (overviewLayout == null) -1 else (0 until overviewLayout.lineCount).sumOf { overviewLayout.getEllipsisCount(it) }
                    val complete = overviewLayout != null && overviewLayout.lineCount > 0 && overviewLayout.getLineEnd(overviewLayout.lineCount-1) >= description.length && ellipsis == 0
                    android.util.Log.i("VisionNativePreview","owner_carousel width=$widthDp titleX=${b.tvSwiperTitle.left} controlsBottom=$controlsBottom shelfTitleTop=$shelfTitleTop shelfPostersTop=$shelfPostersTop artTop=${b.ivSwiperFeatureArt.top} artBottom=${b.ivSwiperFeatureArt.bottom} ellipsis=$ellipsis complete=$complete")
                    if (controlsBottom+dp(8)>shelfTitleTop) errors.add("$widthDp: controls overlap shelf title")
                    if (b.tvSwiperTitle.left>dp(28) || b.tvSwiperOverview.left>dp(28)) errors.add("$widthDp: excessive sidebar gap")
                    if (!complete) errors.add("$widthDp: description truncated")
                    if (b.ivSwiperFeatureArt.top!=0 || b.ivSwiperFeatureArt.right!=b.root.width) errors.add("$widthDp: art does not reach top/right edge")
                    if (b.ivSwiperFeatureArt.bottom<shelfPostersTop+dp(4)) errors.add("$widthDp: art does not extend behind posters")
                }
                assertTrue(errors.joinToString("; "), errors.isEmpty())
            }
        } finally {
            prefs.edit().putBoolean("VISION_NATIVE_TRAILER",previous).commit()
            scenario.close()
        }
    }

    @Test fun featuredFadeBlendsBothEdgesWithoutColorBars() {
        val width = 400
        val height = 220
        val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val art = android.graphics.Color.rgb(180, 90, 60)
        val shade = android.graphics.Color.rgb(20, 28, 37)
        canvas.drawColor(art)
        com.streamflixreborn.streamflix.utils.FocusTrailerPreview.FeaturedArtworkFade().apply {
            setBounds(0, 0, width, height)
            draw(canvas)
        }
        fun near(a: Int, b: Int): Boolean =
            kotlin.math.abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)) <= 3 &&
            kotlin.math.abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)) <= 3 &&
            kotlin.math.abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b)) <= 3
        assertTrue("Left edge must blend into the same background", near(bitmap.getPixel(0, height / 2), shade))
        assertTrue("Bottom edge must blend into the same background", near(bitmap.getPixel(width - 1, height - 1), shade))
        assertTrue("Right/upper video area must remain clear", near(bitmap.getPixel(width - 1, height / 4), art))
        bitmap.recycle()
    }

    private fun exercisePreview(featured: Boolean, live: Boolean, homeRow: Boolean = false,
                                unavailable: Boolean = false, audioOnlyFirst: Boolean = false,
                                homePosition: Int = 0, forceStall: Boolean = false, checkZoom: Boolean = false, wideFormat: Boolean = false, throttle: Boolean = false, audioEnabled: Boolean = !live) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val policy = com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy
        val scenario = androidx.test.core.app.ActivityScenario.launch(
            com.streamflixreborn.streamflix.activities.main.MainTvActivity::class.java)
        var host: androidx.constraintlayout.widget.ConstraintLayout? = null
        val localAudio = if (live || unavailable || throttle) null else java.io.File.createTempFile(
            "lab218-audio-", ".m4a", instrumentation.targetContext.cacheDir).apply {
            instrumentation.context.assets.open("lab218-synthetic-audio.m4a").use { input ->
                outputStream().use { input.copyTo(it) }
            }
        }
        var backdrop: android.widget.ImageView? = null
        var originalWidth = 0
        val localClip = if (live || unavailable) null else java.io.File.createTempFile(
            "lab218-preview-", ".mp4", instrumentation.targetContext.cacheDir).apply {
            instrumentation.context.assets.open(if (throttle) "lab218-synthetic-long.mp4" else "lab217-synthetic-preview.mp4").use { input ->
                outputStream().use { input.copyTo(it) }
            }
        }
        val localServer = if (throttle) PausedLocalClip(requireNotNull(localClip).readBytes()) else null
        lateinit var row: androidx.recyclerview.widget.RecyclerView
        lateinit var root: androidx.constraintlayout.widget.ConstraintLayout
        lateinit var preview: com.streamflixreborn.streamflix.utils.FocusTrailerPreview
        var cleanupPreview: com.streamflixreborn.streamflix.utils.FocusTrailerPreview? = null
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(instrumentation.targetContext)
        val keys = listOf(policy.ENABLED, policy.DELAY, policy.AUDIO, policy.WIDE, "VISION_NATIVE_TRAILER")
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
                .putBoolean(policy.AUDIO, audioEnabled).putBoolean(policy.WIDE, wideFormat).putBoolean("VISION_NATIVE_TRAILER", true).commit()
            // MainTvActivity requests landscape; wait for its recreated window before installing
            // the fixture, otherwise the test may keep a detached row from the first Activity.
            val stableEnd = android.os.SystemClock.elapsedRealtime() + 15000
            var previousActivity: android.app.Activity? = null
            var stable = 0
            while (stable < 3 && android.os.SystemClock.elapsedRealtime() < stableEnd) {
                scenario.onActivity { activity ->
                    val decor = activity.window.decorView
                    val ready = decor.hasWindowFocus() && decor.width > decor.height && decor.height > 0
                    stable = if (ready && activity === previousActivity) stable + 1 else if (ready) 1 else 0
                    previousActivity = activity
                }
                android.os.SystemClock.sleep(150)
            }
            assertTrue("TV landscape fixture window did not stabilize", stable >= 3)
            scenario.onActivity { activity ->
                fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()
                val layout = androidx.constraintlayout.widget.ConstraintLayout(activity)
                host = layout
                layout.setBackgroundColor(android.graphics.Color.BLACK)
                if (featured) {
                    backdrop = android.widget.ImageView(activity).apply {
                        setImageDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.DKGRAY))
                        isFocusable = false
                    }
                    layout.addView(backdrop, androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(0, dp(260)).apply {
                        startToStart = 0; endToEnd = 0; topToTop = 0
                    })
                }
                row = (if (homeRow) androidx.leanback.widget.HorizontalGridView(activity).apply {
                    setNumRows(1)
                    horizontalSpacing = 0
                } else androidx.recyclerview.widget.RecyclerView(activity).apply {
                    layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
                        activity, androidx.recyclerview.widget.RecyclerView.HORIZONTAL, false)
                }).apply {
                    id = if (homeRow) android.view.View.generateViewId() else com.streamflixreborn.streamflix.R.id.vgv_search_safe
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
                layout.addView(row, androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(if (homeRow) dp(600) else 0, dp(260)).apply {
                    startToStart = 0; endToEnd = 0; topToTop = 0
                })
                activity.setContentView(layout)
            }
            awaitState("Fixture has no laid-out and focused window", 12000) {
                val card = row.findViewHolderForAdapterPosition(homePosition)?.itemView
                card != null && card.width > 0 && card.hasWindowFocus()
            }
            scenario.onActivity {
                root = row.findViewHolderForAdapterPosition(homePosition)!!.itemView as androidx.constraintlayout.widget.ConstraintLayout
                val poster = root.getChildAt(0) as android.widget.ImageView
                originalWidth = root.width
                val resolver: (String) -> NativeTrailerSelection.Media? = if (live) NativeTrailer::resolve else { page ->
                    // Keep the source pending long enough to prove the layout actually expands
                    // before media resolution; then return a local clip or a controlled miss.
                    Thread.sleep(2200)
                    if (audioOnlyFirst && page.endsWith("HOfdboHvshg")) {
                        NativeTrailerSelection.Media(android.net.Uri.fromFile(requireNotNull(localAudio)).toString(), null)
                    } else localClip?.let { NativeTrailerSelection.Media(localServer?.url ?: android.net.Uri.fromFile(it).toString(),
                        localAudio?.let { audio -> android.net.Uri.fromFile(audio).toString() }) }
                }
                preview = com.streamflixreborn.streamflix.utils.FocusTrailerPreview(
                    root, poster, fixedGrid = !featured && !homeRow, featured = featured,
                    featuredBackdrop = backdrop, nativeResolver = resolver)
                cleanupPreview = preview
                root.setOnFocusChangeListener { _, focused -> preview.onFocus(focused) }
                preview.bindCandidates("licensed-sintel-test", true) {
                    if (audioOnlyFirst) listOf("HOfdboHvshg","AAAAAAAAAAA") else listOf("HOfdboHvshg")
                }
                assertTrue("Fixture card could not obtain focus", root.requestFocus())
                android.util.Log.i("VisionNativePreview", "Diagnostic homePosition=$homePosition left=${root.left} rowWidth=${row.width} cardWidth=${root.width}")
                preview.onFocus(true)
            }
            if (!featured) awaitState("Poster never expanded to three cards", 11000) {
                val frame = field("frame") as? android.widget.FrameLayout
                frame != null && frame.width == 3 * originalWidth &&
                    (homePosition == 0 || field("overlayRow") === row)
            }
            if (unavailable) {
                awaitState("Unavailable source did not safely close preview", 8000) {
                    !preview.isShowing && field("nativePlayer") == null &&
                        field("player") == null && root.alpha == 1f && root.width == originalWidth
                }
                return
            }
            if (audioOnlyFirst) awaitState("Audio-only candidate must never become audible", 12000) {
                val player = field("nativePlayer") as? ExoPlayer
                val page = field("nativePage") as? String
                field("nativeRejectedAudioOnlyMuted") == true ||
                    (player != null && page?.endsWith("HOfdboHvshg") == true && player.volume == 0f)
            }
            awaitState("No native rendered frame in actual preview; inspect VisionNativePreview logs", 30000) {
                val exo = field("nativePlayer") as? ExoPlayer
                val texture = field("nativeTexture") as? android.view.TextureView
                exo != null && texture?.isAvailable == true && field("nativeStartup") == null &&
                    exo.isPlaying && exo.currentPosition > 0 && field("player") == null &&
                    (!featured || field("backdropBlurred") == true) &&
                    (live || (exo.currentTracks.groups.any { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO && it.isSelected } &&
                        exo.volume == (if (audioEnabled) 1f else 0f) && exo.audioAttributes.usage == androidx.media3.common.C.USAGE_MEDIA)) &&
                    (!audioOnlyFirst || ((field("nativePage") as? String)?.endsWith("AAAAAAAAAAA") == true && exo.volume == 1f))
            }
            if (audioOnlyFirst && !live) scenario.onActivity {
                assertEquals("Audio-only source must be rejected silently before fallback", true, field("nativeRejectedAudioOnlyMuted"))
            }
            if (homeRow && !live) {
                var firstPosition = 0L
                scenario.onActivity {
                    val exo = field("nativePlayer") as ExoPlayer
                    val texture = field("nativeTexture") as android.view.TextureView
                    assertNull("Artwork still covers a rendered video", field("placeholder"))
                    assertTrue("Video surface is not attached", texture.isAttachedToWindow && texture.isShown)
                    if (homePosition > 0) {
                        assertSame("Grid video must be in the actual row host", row.parent, field("attachedGridHost"))
                    }
                    firstPosition = exo.currentPosition
                }
                awaitState("Video stopped advancing after artwork disappeared", 4000) {
                    val exo = field("nativePlayer") as? ExoPlayer
                    val texture = field("nativeTexture") as? android.view.TextureView
                    exo != null && texture?.isAvailable == true && texture.isShown &&
                        field("placeholder") == null && exo.isPlaying &&
                        exo.currentPosition >= firstPosition + 300L
                }
            }
            if (checkZoom) {
                scenario.onActivity {
                    val exo = field("nativePlayer") as ExoPlayer
                    val texture = field("nativeTexture") as android.view.TextureView
                    val size = exo.videoSize
                    assertTrue("Real video dimensions required", size.width > 0 && size.height > 0)
                    val values = FloatArray(9)
                    texture.getTransform(android.graphics.Matrix()).getValues(values)
                    val sx = values[android.graphics.Matrix.MSCALE_X]
                    val sy = values[android.graphics.Matrix.MSCALE_Y]
                    val sourceAspect = size.width * size.pixelWidthHeightRatio / size.height
                    val displayedAspect = texture.width.toFloat() / texture.height * sx / sy
                    assertEquals("Crop must preserve source proportions", sourceAspect, displayedAspect, 0.06f)
                    assertTrue("Crop should cover viewport with slight overscan", sx >= 1.01f && sy >= 1.01f)
                    if (wideFormat) assertTrue("Expanded format must increase crop, preserving aspect", minOf(sx, sy) >= 1.10f)
                }
            }
            if (throttle) {
                val server = requireNotNull(localServer)
                var stalledPosition = 0L
                var samePlayer: ExoPlayer? = null
                awaitState("Synthetic network pause did not produce actual rebuffer", 14000) {
                    val exo = field("nativePlayer") as? ExoPlayer
                    if (exo != null && exo.playbackState == androidx.media3.common.Player.STATE_BUFFERING &&
                        exo.currentPosition >= 500L && field("nativeHasRenderedFrame") == true) {
                        stalledPosition = exo.currentPosition
                        samePlayer = exo
                        true
                    } else false
                }
                check(stalledPosition > 0L)
                android.util.Log.i("VisionNativePreview", "local_rebuffer_at_ms=$stalledPosition")
                server.resume()
                awaitState("Same player did not advance after synthetic network resumed", 7000) {
                    val exo = field("nativePlayer") as? ExoPlayer
                    exo === samePlayer && exo != null && exo.isPlaying &&
                        exo.currentPosition > stalledPosition + 500L && field("placeholder") == null
                }
                android.util.Log.i("VisionNativePreview", "local_rebuffer_resumed_same_player=true")
                return
            }
            if (forceStall) {
                // Controlled local interruption after actual rendered video. Unlike
                // lowering speed (which can complete naturally), stop leaves the player
                // idle and the media prepared for a bounded recovery on the same source.
                var interruptedPosition = 0L
                scenario.onActivity {
                    val exo = field("nativePlayer") as ExoPlayer
                    assertTrue("Fixture must start playback before the simulated stall", exo.isPlaying)
                    interruptedPosition = exo.currentPosition
                    exo.stop()
                    assertEquals("Controlled player interruption did not enter idle", androidx.media3.common.Player.STATE_IDLE, exo.playbackState)
                    assertTrue("Fixture must keep intent to play", exo.playWhenReady)
                    assertTrue("Interrupted preview should still be displayed", preview.isShowing)
                }
                awaitState("Interrupted preview remained frozen for over five seconds", 5500) {
                    val exo = field("nativePlayer") as? ExoPlayer
                    (exo != null && exo.isPlaying && exo.currentPosition > interruptedPosition + 100L) ||
                        (!preview.isShowing && exo == null && field("placeholder") == null && root.width == originalWidth)
                }
                return
            }
            scenario.onActivity {
                val next = row.findViewHolderForAdapterPosition(if (homePosition == 5) 4 else homePosition + 1)!!.itemView
                assertTrue("Fixture could not move focus", next.requestFocus())
            }
            awaitState("Native preview did not cancel and restore after focus moved", 5000) {
                !preview.isShowing && field("nativePlayer") == null && root.alpha == 1f &&
                    root.width == originalWidth && (!featured || field("backdropBlurred") == false)
            }
        } finally {
            scenario.onActivity {
                cleanupPreview?.stop(false)
                host?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
            }
            scenario.close()
            localServer?.close()
            localClip?.delete()
            localAudio?.delete()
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
    /** Loopback-only synthetic media fixture. Initial burst permits playback;
     * withholding the remaining bytes simulates a temporary transport pause. */
    private class PausedLocalClip(private val bytes: ByteArray) : java.io.Closeable {
        private val sock = java.net.ServerSocket(0, 2, java.net.InetAddress.getByName("127.0.0.1"))
        private val gate = java.util.concurrent.CountDownLatch(1)
        val url = "http://127.0.0.1:" + sock.localPort + "/synthetic.mp4"
        private val worker = kotlin.concurrent.thread(isDaemon = true, name = "vision-local-clip") {
            while (!sock.isClosed) {
                try {
                    sock.accept().use { client ->
                        client.soTimeout = 5000
                        val reader = client.getInputStream().bufferedReader(Charsets.US_ASCII)
                        if (reader.readLine() == null) return@use
                        var offset = 0
                        var ranged = false
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Range: bytes=", ignoreCase = true)) {
                                ranged = true
                                offset = line.substringAfter("=").substringBefore("-").toIntOrNull() ?: 0
                            }
                        }
                        val out = client.getOutputStream()
                        if (offset !in bytes.indices) {
                            out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nConnection: close\r\nContent-Range: bytes */" + bytes.size + "\r\n\r\n").toByteArray())
                            return@use
                        }
                        val status = if (ranged) "206 Partial Content" else "200 OK"
                        val range = if (ranged) "Content-Range: bytes $offset-" + bytes.lastIndex + "/" + bytes.size + "\r\n" else ""
                        out.write(("HTTP/1.1 $status\r\nContent-Type: video/mp4\r\nAccept-Ranges: bytes\r\n" +
                            "Content-Length: " + (bytes.size - offset) + "\r\n" + range + "Connection: close\r\n\r\n").toByteArray())
                        val split = bytes.size * 3 / 10
                        val firstEnd = maxOf(offset, split)
                        if (firstEnd > offset) out.write(bytes, offset, firstEnd - offset)
                        out.flush()
                        if (gate.await(25, java.util.concurrent.TimeUnit.SECONDS)) {
                            out.write(bytes, firstEnd, bytes.size - firstEnd)
                            out.flush()
                        }
                    }
                } catch (_: java.io.IOException) { if (sock.isClosed) break }
            }
        }
        fun resume() { gate.countDown() }
        override fun close() { gate.countDown(); sock.close(); worker.join(1000) }
    }

}

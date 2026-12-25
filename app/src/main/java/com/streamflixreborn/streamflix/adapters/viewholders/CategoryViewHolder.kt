package com.streamflixreborn.streamflix.adapters.viewholders

import android.os.Handler
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.streamflixreborn.streamflix.providers.Lab195Catalogue
import com.streamflixreborn.streamflix.providers.Lab200Library
import com.streamflixreborn.streamflix.utils.ParentalControlUtils
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.os.postDelayed
import androidx.core.view.children
import androidx.navigation.findNavController
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import androidx.viewpager2.widget.ViewPager2
import com.streamflixreborn.streamflix.R
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.databinding.ContentCategorySwiperMobileBinding
import com.streamflixreborn.streamflix.databinding.ContentCategorySwiperTvBinding
import com.streamflixreborn.streamflix.databinding.ItemCategoryMobileBinding
import com.streamflixreborn.streamflix.databinding.ItemCategoryTvBinding
import com.streamflixreborn.streamflix.fragments.home.HomeMobileFragment
import com.streamflixreborn.streamflix.fragments.home.HomeTvFragment
import com.streamflixreborn.streamflix.fragments.home.HomeTvFragmentDirections
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.Show
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.ui.SpacingItemDecoration
import com.streamflixreborn.streamflix.utils.format
import com.streamflixreborn.streamflix.utils.getCurrentFragment
import com.streamflixreborn.streamflix.utils.toActivity
import java.util.Locale
import com.streamflixreborn.streamflix.utils.UserPreferences
import com.streamflixreborn.streamflix.providers.Provider
import com.streamflixreborn.streamflix.providers.ProviderSelection
import com.streamflixreborn.streamflix.database.AppDatabase

class CategoryViewHolder(
    private val _binding: ViewBinding
) : RecyclerView.ViewHolder(
    _binding.root
) {

    private val context = itemView.context
    private lateinit var category: Category
    private var featuredPreview: com.streamflixreborn.streamflix.utils.FocusTrailerPreview? = null
    private var featuredArtKey: String? = null
    private val baselineOverviewTextPx = (_binding as? ContentCategorySwiperTvBinding)?.tvSwiperOverview?.textSize

    val childRecyclerView: RecyclerView?
        get() = when (_binding) {
            is ItemCategoryMobileBinding -> _binding.rvCategory
            is ItemCategoryTvBinding -> _binding.hgvCategory
            is ContentCategorySwiperMobileBinding -> _binding.vpCategorySwiper.javaClass
                .getDeclaredField("mRecyclerView").let {
                    it.isAccessible = true
                    it.get(_binding.vpCategorySwiper) as RecyclerView
                }
            else -> null
        }

    private var archiveScroll: RecyclerView.OnScrollListener? = null
    private var archiveJob: kotlinx.coroutines.Job? = null

    private fun followArchive(row: RecyclerView, mobile: Boolean) {
        archiveJob?.cancel()
        archiveScroll?.let { row.removeOnScrollListener(it) }
        archiveScroll = null
        val film = category.name == "Archivio film"
        if (!film && category.name != "Archivio serie TV") return
        val owner = category
        val source = UserPreferences.currentProvider ?: return
        val cards = owner.list.toMutableList()
        var page = 1
        var more = true
        val listener = object: RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (!more || owner !== category || archiveJob?.isActive == true || rv.childCount == 0) return
                val last = (0 until rv.childCount).maxOf { rv.getChildAdapterPosition(rv.getChildAt(it)) }
                if (last < cards.size-4) return
                val scope = rv.findViewTreeLifecycleOwner()?.lifecycleScope ?: return
                archiveJob = scope.launch {
                    try {
                        val batch = withContext(Dispatchers.IO) {
                            Lab195Catalogue.next<AppAdapter.Item>(page,cards.mapTo(hashSetOf()) { Lab200Library.key(it) },
                                { Lab200Library.key(it) }, { ParentalControlUtils.filterItems(it) }) { number ->
                                if (film) source.getMovies(number) else source.getTvShows(number)
                            }
                        }
                        if (owner !== category || source.name != UserPreferences.currentProvider?.name) return@launch
                        page = batch.page
                        more = batch.more
                        batch.additions.forEach { show ->
                            when(show) {
                                is Movie -> show.itemType = if (mobile) AppAdapter.Type.MOVIE_MOBILE_ITEM else AppAdapter.Type.MOVIE_TV_ITEM
                                is TvShow -> show.itemType = if (mobile) AppAdapter.Type.TV_SHOW_MOBILE_ITEM else AppAdapter.Type.TV_SHOW_TV_ITEM
                            }
                        }
                        cards.addAll(batch.additions)
                        if (batch.additions.isNotEmpty()) rv.post {
                            if (category === owner) (rv.adapter as? AppAdapter)?.submitList(cards.toList())
                        }
                    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                    catch (e: Exception) { android.util.Log.w("HomeArchive","Pagina non disponibile",e) }
                }
            }
        }
        archiveScroll = listener
        row.addOnScrollListener(listener)
        row.post { if (archiveScroll === listener) listener.onScrolled(row,0,0) }
    }

    fun bind(
        category: Category,
        onMovieClick: ((Movie) -> Unit)? = null,
        onTvShowClick: ((TvShow) -> Unit)? = null,
        onMovieLongClick: ((Movie) -> Unit)? = null,
        onTvShowLongClick: ((TvShow) -> Unit)? = null,
    ) {
        this.category = category

        when (_binding) {
            is ItemCategoryMobileBinding -> displayMobileItem(_binding, onMovieClick, onTvShowClick, onMovieLongClick, onTvShowLongClick)
            is ItemCategoryTvBinding -> displayTvItem(_binding, onMovieClick, onTvShowClick, onMovieLongClick, onTvShowLongClick)
            is ContentCategorySwiperMobileBinding -> displayMobileSwiper(_binding, onMovieClick, onTvShowClick, onMovieLongClick, onTvShowLongClick)
            is ContentCategorySwiperTvBinding -> displayTvSwiper(_binding)
        }
    }

    private fun displayMobileItem(
        binding: ItemCategoryMobileBinding,
        onMovieClick: ((Movie) -> Unit)?,
        onTvShowClick: ((TvShow) -> Unit)?,
        onMovieLongClick: ((Movie) -> Unit)?,
        onTvShowLongClick: ((TvShow) -> Unit)?,
    ) {
        binding.tvCategoryTitle.text = category.name

        binding.rvCategory.apply {
            val categoryAdapter = (adapter as? AppAdapter) ?: AppAdapter().also { adapter = it }
            categoryAdapter.apply {
                this.onMovieClickListener = onMovieClick
                this.onTvShowClickListener = onTvShowClick
                this.onMovieLongClickListener = onMovieLongClick
                this.onTvShowLongClickListener = onTvShowLongClick
                submitList(category.list)
            }
            followArchive(binding.rvCategory,true)
            if (itemDecorationCount == 0) {
                addItemDecoration(SpacingItemDecoration(category.itemSpacing))
            }
        }
    }

    private fun layoutNativeShelf(binding: ItemCategoryTvBinding) {
        val native = context.toActivity()?.getCurrentFragment() is HomeTvFragment &&
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean("VISION_NATIVE_TRAILER",false)
        val density = context.resources.displayMetrics.density
        fun dp(n:Int) = (n*density).toInt()
        val p = binding.tvCategoryTitle.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
        p.marginStart = dp(if (native) 20 else 70)
        binding.tvCategoryTitle.layoutParams = p
        val grid = binding.hgvCategory
        grid.setPaddingRelative(dp(if (native) 20 else 70),grid.paddingTop,grid.paddingEnd,grid.paddingBottom)
        // The entire shelf, including its heading and first poster, stays above the hero.
        binding.root.translationZ = if (native) dp(4).toFloat() else 0f
    }

    private fun displayTvItem(
        binding: ItemCategoryTvBinding,
        onMovieClick: ((Movie) -> Unit)?,
        onTvShowClick: ((TvShow) -> Unit)?,
        onMovieLongClick: ((Movie) -> Unit)?,
        onTvShowLongClick: ((TvShow) -> Unit)?,
    ) {
        layoutNativeShelf(binding)
        binding.tvCategoryTitle.text = category.name
        binding.hgvCategory.apply {
            setRowHeight(ViewGroup.LayoutParams.WRAP_CONTENT)

            val categoryAdapter = (adapter as? AppAdapter) ?: AppAdapter().also { adapter = it }
            categoryAdapter.apply {
                this.onMovieClickListener = onMovieClick
                this.onTvShowClickListener = onTvShowClick
                this.onMovieLongClickListener = onMovieLongClick
                this.onTvShowLongClickListener = onTvShowLongClick
                submitList(category.list)
            }
            followArchive(binding.hgvCategory,false)
            setItemSpacing(category.itemSpacing)

            isFocusable = true
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
    }


    private fun displayMobileSwiper(
        binding: ContentCategorySwiperMobileBinding,
        onMovieClick: ((Movie) -> Unit)?,
        onTvShowClick: ((TvShow) -> Unit)?,
        onMovieLongClick: ((Movie) -> Unit)?,
        onTvShowLongClick: ((TvShow) -> Unit)?,
    ) {
        binding.tvCategoryTitle.text = category.name
        val handler = Handler(Looper.getMainLooper())
        handler.postDelayed(8_000) {
            binding.vpCategorySwiper.currentItem += 1
        }

        val items = listOf(
            listOfNotNull(category.list.lastOrNull()),
            category.list,
            listOfNotNull(category.list.firstOrNull()),
        ).flatten()
        binding.vpCategorySwiper.apply {
            adapter = AppAdapter().apply {
                this.onMovieClickListener = onMovieClick
                this.onTvShowClickListener = onTvShowClick
                this.onMovieLongClickListener = onMovieLongClick
                this.onTvShowLongClickListener = onTvShowLongClick
                submitList(category.list)
                post { (adapter as AppAdapter).submitList(items) }
            }
        }

        binding.llDotsIndicator.apply {
            removeAllViews()
            repeat(category.list.size) {
                val view = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(15, 15).apply {
                        setMargins(10, 0, 10, 0)
                    }
                    setBackgroundResource(R.drawable.bg_dot_indicator)
                }
                addView(view)
            }
        }

        binding.vpCategorySwiper.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                val indicatorPosition = when (position) {
                    0 -> category.list.lastIndex
                    items.lastIndex -> 0
                    else -> position - 1
                }
                binding.llDotsIndicator.children.forEachIndexed { index, view ->
                    view.isSelected = (indicatorPosition == index)
                }

                handler.removeCallbacksAndMessages(null)
                handler.postDelayed(8_000) {
                    binding.vpCategorySwiper.currentItem += 1
                }
            }

            override fun onPageScrollStateChanged(state: Int) {
                if (state == ViewPager2.SCROLL_STATE_IDLE) {
                    when (binding.vpCategorySwiper.currentItem) {
                        0 -> binding.vpCategorySwiper.setCurrentItem(
                            items.lastIndex - 1,
                            false
                        )
                        items.lastIndex -> binding.vpCategorySwiper.setCurrentItem(
                            1,
                            false
                        )
                    }
                }
            }
        })
    }

    private fun layoutNativeFeatured(binding: ContentCategorySwiperTvBinding) {
        val native = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean("VISION_NATIVE_TRAILER",false)
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        // Keep the official player layout unchanged; lift native hero controls and
        // allow a continuous larger image/video to extend behind the first shelf.
        fun topMargin(view: android.view.View, nativeDp: Int, normalDp: Int) {
            val p = view.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
            p.topMargin = dp(if (native) nativeDp else normalDp)
            view.layoutParams = p
        }
        topMargin(binding.tvCategoryTitle,6,32)
        topMargin(binding.tvSwiperTitle,8,20)
        topMargin(binding.tvSwiperOverview,8,30)
        topMargin(binding.btnSwiperWatchNow,10,30)
        binding.root.minimumHeight = if (native) (context.resources.displayMetrics.heightPixels * 0.78f).toInt() else 0
        val titleParams = binding.tvCategoryTitle.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
        titleParams.marginStart = dp(if (native) 20 else 70)
        binding.tvCategoryTitle.layoutParams = titleParams
        val textGuide = binding.root.findViewById<androidx.constraintlayout.widget.Guideline>(R.id.guideline1)
        val textGuideParams = textGuide.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
        textGuideParams.guidePercent = if (native) 0.54f else 0.45f
        textGuide.layoutParams = textGuideParams
        binding.tvSwiperOverview.apply {
            if (native) {
                minLines = 0
                maxLines = Int.MAX_VALUE
                ellipsize = null
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            } else {
                setLines(5)
                ellipsize = android.text.TextUtils.TruncateAt.END
                baselineOverviewTextPx?.let { setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, it) }
            }
        }
        val guide = binding.root.findViewById<androidx.constraintlayout.widget.Guideline>(R.id.guideline_backdrop)
        val guideParams = guide.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
        guideParams.guidePercent = if (native) 0.22f else 0.28f
        guide.layoutParams = guideParams
        val art = binding.ivSwiperFeatureArt
        val params = art.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
        params.startToStart = if (native) R.id.guideline_backdrop else R.id.guideline1
        params.endToEnd = 0
        params.topToTop = if (native) 0 else R.id.tv_swiper_title
        params.bottomToBottom = if (native) 0 else -1
        params.dimensionRatio = if (native) null else "H,16:9"
        params.marginStart = if (native) 0 else dp(12)
        params.marginEnd = if (native) 0 else dp(20)
        art.layoutParams = params
        art.foreground = if (native) com.streamflixreborn.streamflix.utils.FocusTrailerPreview.FeaturedArtworkFade() else null
        // Text stays above the native image only; never overlay the official iframe.
        val controls = listOf(binding.tvCategoryTitle,binding.tvSwiperTitle,binding.tvSwiperTvShowLastEpisode,
            binding.tvSwiperQuality,binding.tvSwiperReleased,binding.ivSwiperRatingIcon,binding.tvSwiperRating,
            binding.tvSwiperOverview,binding.btnSwiperWatchNow,binding.pbSwiperProgress,binding.llDotsIndicator)
        controls.forEach { it.translationZ = if (native) dp(2).toFloat() else 0f }
        val dots = binding.llDotsIndicator.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
        if (native) {
            dots.topToBottom = R.id.pb_swiper_progress
            dots.startToStart = R.id.btn_swiper_watch_now
            dots.endToEnd = -1
            dots.bottomToBottom = -1
        } else {
            dots.topToBottom = R.id.iv_swiper_feature_art
            dots.startToStart = R.id.iv_swiper_feature_art
            dots.endToEnd = R.id.iv_swiper_feature_art
            dots.bottomToBottom = 0
        }
        binding.llDotsIndicator.layoutParams = dots
        val watch = binding.btnSwiperWatchNow.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
        watch.bottomMargin = if (native) dp(126) else dp(50)
        // The tall hero expands the parent: keep the button anchored to the
        // overview instead of letting the default 50% vertical bias pull it down.
        watch.verticalBias = if (native) 0f else 0.5f
        binding.btnSwiperWatchNow.layoutParams = watch
        val rowParams = binding.root.layoutParams as? androidx.recyclerview.widget.RecyclerView.LayoutParams
        if (rowParams != null) {
            // The following row is drawn over just the lower edge of the native hero.
            // Account for Home's 20dp row gap, category title and its 16dp margin.
            rowParams.bottomMargin = if (native) -dp(78) else 0
            binding.root.layoutParams = rowParams
        }
    }

    private fun displayTvSwiper(binding: ContentCategorySwiperTvBinding) {
        layoutNativeFeatured(binding)
        binding.tvCategoryTitle.text = category.name
        val selected = category.list.getOrNull(category.selectedIndex) as? Show ?: return

        fun checkProviderAndRun(show: Show, action: () -> Unit) {
            when (show) {
                is Movie -> ProviderSelection.select(show.providerName, show.providerEndpoint)
                is TvShow -> ProviderSelection.select(show.providerName, show.providerEndpoint)
            }
            action()
        }
        
        // Aggiornamento dello sfondo forzato per TV all'inizio o al cambio indice
        val poster = when (selected) {
            is Movie -> selected.banner
            is TvShow -> selected.banner
            else -> null
        }
        
        when (val fragment = context.toActivity()?.getCurrentFragment()) {
            is HomeTvFragment -> {
                if (poster != null) {
                    fragment.updateBackground(poster, false) // Imposta lo sfondo senza marcare come focalizzato
                }
                
                // Se l'elemento è stato appena selezionato (indice cambiato), assicura che l'aggiornamento sia visibile
                if (category.selectedIndex == category.list.indexOf(selected)) {
                    fragment.resetSwiperSchedule() // Cancella eventuali callback di rotazione: navigazione manuale.
                }
            }
        }

        val art = poster ?: when (selected) {
            is Movie -> selected.poster
            is TvShow -> selected.poster
        }
        val preview = featuredPreview ?: com.streamflixreborn.streamflix.utils.FocusTrailerPreview(
            binding.root,binding.ivSwiperFeatureArt,featured=true,
            featuredBackdrop=binding.ivSwiperBackdrop).also { featuredPreview = it }
        val modelId = when (selected) { is Movie -> selected.id; is TvShow -> selected.id }
        preview.bindCandidates("featured:$modelId:${category.selectedIndex}",true,
            fallback = com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy.videoId(when (selected) {
                is Movie -> selected.trailer
                is TvShow -> selected.trailer
            })) {
            when (selected) {
                is Movie -> com.streamflixreborn.streamflix.utils.TmdbUtils.moviePreviewTrailers(selected)
                is TvShow -> com.streamflixreborn.streamflix.utils.TmdbUtils.tvPreviewTrailers(selected)
            }.mapNotNull(com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy::videoId)
        }
        // Backdrop and hero still are normal static images, not video masks.
        // Do not reload them on unrelated adapter rebinds while the same trailer plays.
        if (featuredArtKey != art || binding.ivSwiperFeatureArt.drawable == null) {
            featuredArtKey = art
            binding.ivSwiperBackdrop.foreground =
                com.streamflixreborn.streamflix.utils.FocusTrailerPreview.FeaturedArtworkFade()
            com.bumptech.glide.Glide.with(binding.ivSwiperFeatureArt)
                .load(art).centerCrop().fallback(R.drawable.glide_fallback_cover).into(binding.ivSwiperFeatureArt)
            com.bumptech.glide.Glide.with(binding.ivSwiperBackdrop)
                .load(art).centerCrop().into(binding.ivSwiperBackdrop)
        }
        binding.btnSwiperWatchNow.setOnFocusChangeListener { _, focused ->
            preview.onFocus(focused)
            (context.toActivity()?.getCurrentFragment() as? HomeTvFragment)?.let {
                if (focused) it.pinBackground(null) else it.releasePinnedBackground()
            }
        }
        if (binding.btnSwiperWatchNow.hasFocus()) preview.onFocus(true)

        binding.tvSwiperTitle.text = when (selected) {
            is Movie -> selected.title
            is TvShow -> selected.title
        }

        binding.tvSwiperTvShowLastEpisode.apply {
            text = when (selected) {
                is TvShow -> selected.seasons.lastOrNull()?.let { season ->
                    season.episodes.lastOrNull()?.let { episode ->
                        if (season.number != 0) {
                            context.getString(
                                R.string.tv_show_item_season_number_episode_number,
                                season.number,
                                episode.number
                            )
                        } else {
                            context.getString(
                                R.string.tv_show_item_episode_number,
                                episode.number
                            )
                        }
                    }
                } ?: context.getString(R.string.tv_show_item_type)
                else -> context.getString(R.string.movie_item_type)
            }
        }

        binding.tvSwiperQuality.apply {
            text = when (selected) {
                is Movie -> selected.quality
                is TvShow -> selected.quality
            }
            visibility = when {
                text.isNullOrEmpty() -> View.GONE
                else -> View.VISIBLE
            }
        }

        binding.tvSwiperReleased.apply {
            text = when (selected) {
                is Movie -> selected.released?.format("yyyy")
                is TvShow -> selected.released?.format("yyyy")
            }
            visibility = when {
                text.isNullOrEmpty() -> View.GONE
                else -> View.VISIBLE
            }
        }

        binding.tvSwiperRating.apply {
            text = when (selected) {
                is Movie -> selected.rating?.let { String.format(Locale.ROOT, "%.1f", it) }
                is TvShow -> selected.rating?.let { String.format(Locale.ROOT, "%.1f", it) }
            }
            visibility = when {
                text.isNullOrEmpty() -> View.GONE
                else -> View.VISIBLE
            }
        }

        binding.ivSwiperRatingIcon.visibility = binding.tvSwiperRating.visibility

        binding.tvSwiperOverview.text = when (selected) {
            is Movie -> selected.overview
            is TvShow -> selected.overview
        }


        binding.btnSwiperWatchNow.apply {
            setOnClickListener {
                preview.stop(false)
                checkProviderAndRun(selected) {
                    findNavController().navigate(
                        when (selected) {
                            is Movie -> HomeTvFragmentDirections.actionHomeToMovie(selected.id)
                            is TvShow -> HomeTvFragmentDirections.actionHomeToTvShow(
                                id = selected.id,
                                poster = selected.poster,
                                banner = selected.banner,
                            )
                        }
                    )
                }
            }
            setOnKeyListener { _, _, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && category.selectedIndex == 0) return@setOnKeyListener false
                            preview.stop(false)
                            when (val fragment = context.toActivity()?.getCurrentFragment()) {
                                is HomeTvFragment -> fragment.resetSwiperSchedule()
                            }
                            category.selectedIndex = (category.selectedIndex + (if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1) + category.list.size) % category.list.size
                            when (val fragment = context.toActivity()?.getCurrentFragment()) {
                                is HomeTvFragment -> when (val it = category.list[category.selectedIndex]) {
                                    is Movie -> fragment.updateBackground(it.banner, true)
                                    is TvShow -> fragment.updateBackground(it.banner, true)
                                }
                            }
                            bindingAdapter?.notifyItemChanged(bindingAdapterPosition)
                            return@setOnKeyListener true
                        }
                    }
                }
                false
            }
        }

        binding.pbSwiperProgress.apply {
            val watchHistory = when (selected) {
                is Movie -> selected.watchHistory
                is TvShow -> null
            }

            progress = when {
                watchHistory != null -> (watchHistory.lastPlaybackPositionMillis * 100 / watchHistory.durationMillis.toDouble()).toInt()
                else -> 0
            }
            visibility = when {
                watchHistory != null -> View.VISIBLE
                else -> View.GONE
            }
        }

        binding.llDotsIndicator.apply {
            removeAllViews()
            repeat(category.list.size) { index ->
                val view = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(15, 15).apply {
                        setMargins(10, 0, 10, 0)
                    }
                    setBackgroundResource(R.drawable.bg_dot_indicator)
                    isSelected = (category.selectedIndex == index)
                }
                addView(view)
            }
        }
    }
}

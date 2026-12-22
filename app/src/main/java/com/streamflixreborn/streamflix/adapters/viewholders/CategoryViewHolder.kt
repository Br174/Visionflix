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

    private fun displayTvItem(
        binding: ItemCategoryTvBinding,
        onMovieClick: ((Movie) -> Unit)?,
        onTvShowClick: ((TvShow) -> Unit)?,
        onMovieLongClick: ((Movie) -> Unit)?,
        onTvShowLongClick: ((TvShow) -> Unit)?,
    ) {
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

    private fun displayTvSwiper(binding: ContentCategorySwiperTvBinding) {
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

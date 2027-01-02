package com.streamflixreborn.streamflix.fragments.people

import android.os.Bundle
import androidx.core.view.doOnNextLayout
import androidx.navigation.fragment.findNavController
import com.streamflixreborn.streamflix.models.Show
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.streamflixreborn.streamflix.R
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.database.AppDatabase
import com.streamflixreborn.streamflix.databinding.FragmentPeopleTvBinding
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.People
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.utils.CacheUtils
import com.streamflixreborn.streamflix.utils.LoggingUtils
import com.streamflixreborn.streamflix.utils.format
import com.streamflixreborn.streamflix.utils.viewModelsFactory
import kotlinx.coroutines.launch

class PeopleTvFragment : Fragment() {

    private var hasAutoCleared409: Boolean = false

    private var _binding: FragmentPeopleTvBinding? = null
    private val binding get() = _binding!!

    private val args by navArgs<PeopleTvFragmentArgs>()
    private val database by lazy { AppDatabase.getInstance(requireContext()) }
    private val viewModel by viewModelsFactory { PeopleViewModel(args.id, database, args.name, args.image) }

    private val appAdapter = AppAdapter()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPeopleTvBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        initializePeople()

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.state.flowWithLifecycle(lifecycle, Lifecycle.State.STARTED).collect { state ->
                when (state) {
                    PeopleViewModel.State.Loading -> binding.isLoading.apply {
                        root.visibility = View.VISIBLE
                        pbIsLoading.visibility = View.VISIBLE
                        gIsLoadingRetry.visibility = View.GONE
                    }
                    PeopleViewModel.State.LoadingMore -> appAdapter.isLoading = true
                    is PeopleViewModel.State.SuccessLoading -> {
                        displayPeople(state.people, state.hasMore)
                        appAdapter.isLoading = false
                        binding.isLoading.root.visibility = View.GONE
                    }
                    is PeopleViewModel.State.FailedLoading -> {
                        val code = (state.error as? retrofit2.HttpException)?.code()
                        if (code == 409 && !hasAutoCleared409) {
                            hasAutoCleared409 = true
                            CacheUtils.clearAppCache(requireContext())
                            android.widget.Toast.makeText(requireContext(), getString(com.streamflixreborn.streamflix.R.string.clear_cache_done_409), android.widget.Toast.LENGTH_SHORT).show()
                            if (appAdapter.isLoading) appAdapter.isLoading = false
                            viewModel.getPeople(args.id)
                            return@collect
                        }
                        Toast.makeText(
                            requireContext(),
                            state.error.message ?: "",
                            Toast.LENGTH_SHORT
                        ).show()
                        if (appAdapter.isLoading) {
                            appAdapter.isLoading = false
                        } else {
                            binding.isLoading.apply {
                                pbIsLoading.visibility = View.GONE
                                gIsLoadingRetry.visibility = View.VISIBLE
                                btnIsLoadingRetry.setOnClickListener { viewModel.getPeople(args.id) }
                                btnIsLoadingClearCache.setOnClickListener {
                                    CacheUtils.clearAppCache(requireContext())
                                    android.widget.Toast.makeText(requireContext(), getString(com.streamflixreborn.streamflix.R.string.clear_cache_done), android.widget.Toast.LENGTH_SHORT).show()
                                    viewModel.getPeople(args.id)
                                }
                                btnIsLoadingErrorDetails.setOnClickListener {
                                    LoggingUtils.showErrorDialog(requireContext(), state.error)
                                }
                                btnIsLoadingRetry.requestFocus()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        binding.vgvPeopleFilmography.let { grid ->
            viewModel.gridPosition = grid.layoutManager?.onSaveInstanceState()
            viewModel.gridFocus = if (grid.hasFocus()) grid.selectedPosition else -1
            grid.adapter = null
        }
        super.onDestroyView()
        _binding = null
    }


    private fun initializePeople() {
        binding.vgvPeopleFilmography.apply {
            itemAnimator = null
            adapter = appAdapter.apply {
                stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
            }
            setItemSpacing(20)
        }
    }

    private fun displayPeople(people: People, hasMore: Boolean) {
        binding.tvPeopleName.text = people.name.takeIf { it.isNotEmpty() } ?: args.name

        binding.ivPeopleImage.apply {
            clipToOutline = true
            Glide.with(context)
                .load(people.image ?: args.image)
                .placeholder(R.drawable.ic_person_placeholder)
                .centerCrop()
                .transition(DrawableTransitionOptions.withCrossFade())
                .into(this)
        }

        binding.tvPeopleBirthday.text = people.birthday?.format("dd MMM yyyy")

        binding.gPeopleBirthday.visibility = when {
            binding.tvPeopleBirthday.text.isNullOrEmpty() -> View.GONE
            else -> View.VISIBLE
        }

        binding.tvPeopleDeathday.text = people.deathday?.format("dd MMM yyyy")

        binding.gPeopleDeathday.visibility = when {
            binding.tvPeopleDeathday.text.isNullOrEmpty() -> View.GONE
            else -> View.VISIBLE
        }

        binding.tvPeopleBirthplace.text = people.placeOfBirth

        binding.gPeopleBirthplace.visibility = when {
            binding.tvPeopleBirthplace.text.isNullOrEmpty() -> View.GONE
            else -> View.VISIBLE
        }

        if (viewModel.stripFocus >= 0) binding.vgvPeopleFilmography.tag = "returning-to-featured"
        controls(binding.artistPanel, people.filmography)
        render(people.filmography)
        viewModel.gridPosition?.let { position ->
            binding.vgvPeopleFilmography.layoutManager?.onRestoreInstanceState(position)
            viewModel.gridPosition = null
        }
        if (viewModel.gridFocus >= 0 && viewModel.stripFocus < 0) {
            val pos = viewModel.gridFocus
            viewModel.gridFocus = -1
            binding.vgvPeopleFilmography.post {
                _binding?.vgvPeopleFilmography?.apply {
                    if (pos < appAdapter.itemCount) selectedPosition = pos
                    requestFocus()
                }
            }
        }
        if (hasMore) {
            appAdapter.setOnLoadMoreListener { viewModel.loadMorePeopleFilmography() }
        } else {
            appAdapter.setOnLoadMoreListener(null)
        }
    }

    private fun render(all: List<Show>) {
        appAdapter.submitList(ArtistList.select(all, viewModel.credits, viewModel.role, viewModel.sort).onEach {
            when (it) {
                is Movie -> it.itemType = AppAdapter.Type.MOVIE_GRID_TV_ITEM
                is TvShow -> it.itemType = AppAdapter.Type.TV_SHOW_GRID_TV_ITEM
            }
        })
    }

    private fun controls(panel: ArtistPanel, all: List<Show>) {
        panel.bind(viewModel, all.distinctBy { it.artistKey() }, true, { film ->
            findNavController().navigate(PeopleTvFragmentDirections.actionPeopleToMovie(id = film.id))
        }, {
            com.streamflixreborn.streamflix.utils.FocusTrailerPreview.stopActive()
            (activity as? com.streamflixreborn.streamflix.activities.main.MainTvActivity)?.clearRememberedPoster(this)
            render(all)
            binding.vgvPeopleFilmography.apply {
                if (appAdapter.items.isNotEmpty()) {
                    setSelectedPosition(0)
                    requestLayout()
                    doOnNextLayout {
                        if (_binding?.vgvPeopleFilmography === this && selectedPosition <= 0)
                            findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() ?: requestFocus()
                    }
                }
            }
        })
    }
}

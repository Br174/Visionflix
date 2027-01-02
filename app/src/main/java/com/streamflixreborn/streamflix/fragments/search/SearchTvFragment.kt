package com.streamflixreborn.streamflix.fragments.search

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.ScrollView
import android.view.ViewTreeObserver
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.leanback.widget.HorizontalGridView
import androidx.leanback.widget.OnChildViewHolderSelectedListener
import androidx.leanback.widget.SearchEditText
import androidx.leanback.widget.VerticalGridView
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import com.streamflixreborn.streamflix.R
import com.streamflixreborn.streamflix.adapters.AppAdapter
import com.streamflixreborn.streamflix.activities.main.MainTvActivity
import com.streamflixreborn.streamflix.adapters.viewholders.MovieViewHolder
import com.streamflixreborn.streamflix.adapters.viewholders.TvShowViewHolder
import com.streamflixreborn.streamflix.database.AppDatabase
import com.streamflixreborn.streamflix.models.Category
import com.streamflixreborn.streamflix.models.Genre
import com.streamflixreborn.streamflix.models.Movie
import com.streamflixreborn.streamflix.models.People
import com.streamflixreborn.streamflix.models.TvShow
import com.streamflixreborn.streamflix.providers.AdvancedSearchFilters
import com.streamflixreborn.streamflix.providers.IptvProvider
import com.streamflixreborn.streamflix.providers.Provider
import com.streamflixreborn.streamflix.providers.ProviderSelection
import com.streamflixreborn.streamflix.providers.TmdbProvider
import com.streamflixreborn.streamflix.utils.UserPreferences
import com.streamflixreborn.streamflix.utils.FocusTrailerPreview
import com.streamflixreborn.streamflix.utils.TvCrashDiagnostics
import com.streamflixreborn.streamflix.utils.VoiceRecognitionHelper
import com.streamflixreborn.streamflix.utils.hideKeyboard
import java.util.Calendar
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SearchTvFragment : Fragment() {

    private lateinit var rootView: View
    private lateinit var vgvSearch: VerticalGridView
    private lateinit var pbSearch: ProgressBar
    private lateinit var tvIndexProgress: TextView
    private lateinit var searchHeader: LinearLayout
    private lateinit var etSearch: SearchEditText
    private lateinit var btnSearchClear: ImageView
    private lateinit var btnSearchVoice: ImageView
    private lateinit var llGlobalSearch: LinearLayout
    private lateinit var ivGlobalSearchSwitch: ImageView
    private lateinit var filterContainer: LinearLayout

    private var searchViewModel: SearchViewModel? = null
    private var voiceHelper: VoiceRecognitionHelper? = null
    private var actorSearchJob: Job? = null
    private var directorSearchJob: Job? = null
    private var isGlobalSearchChecked = false
    private var currentGridColumns = 1
    private var suppressActorTextChange = false
    private var suppressDirectorTextChange = false
    // The advanced drawer opens only after an explicit remote-control action.
    private var filterPanelExpanded = false
    private var pendingFocusFirstResult = false

    private var typeSelector: DropdownSelector<AdvancedSearchFilters.ContentType>? = null
    private var italianSelector: DropdownSelector<AdvancedSearchFilters.ItalianFilter>? = null
    private var yearSelector: DropdownSelector<Int?>? = null
    private var genreSelector: DropdownSelector<AdvancedSearchFilters.GenreFilter>? = null
    private val selectedGenres = linkedSetOf<AdvancedSearchFilters.GenreFilter>()
    private var fromSelector: DropdownSelector<Int?>? = null
    private var toSelector: DropdownSelector<Int?>? = null
    private var selectedSort: AdvancedSearchFilters.SortFilter = AdvancedSearchFilters.SortFilter.POPULARITY
    private var platformSelector: DropdownSelector<AdvancedSearchFilters.PlatformFilter>? = null
    private var countrySelector: DropdownSelector<AdvancedSearchFilters.CountryFilter>? = null
    private var actorEdit: EditText? = null
    private var directorEdit: EditText? = null
    private var actorSuggestionsGrid: HorizontalGridView? = null
    private var directorSuggestionsGrid: HorizontalGridView? = null
    private var actorFallbackSuggestions: LinearLayout? = null
    private var directorFallbackSuggestions: LinearLayout? = null
    private var filterPanelBody: LinearLayout? = null
    private var filterPanelScroll: ScrollView? = null
    private var filterActionRow: LinearLayout? = null
    private var navigationFocusObserver: ViewTreeObserver.OnGlobalFocusChangeListener? = null
    private var afterFilterReturnPending = false
    private var btnApplyFilters: TextView? = null
    private var btnResetFilters: TextView? = null
    private var filterFocusSentinel: View? = null
    private var dropdownArrow: TextView? = null
    private var quickAll: TextView? = null
    private var quickCountry: TextView? = null
    private var quickGenre: TextView? = null
    private var quickAudio: TextView? = null
    private var quickCollection: TextView? = null
    private var quickPlatform: TextView? = null
    private var quickYear: TextView? = null
    private var selectedCollection = AdvancedSearchFilters.CollectionFilter.ALL
    private var hasShownPartialIndexNotice = false
    private var quickDate: TextView? = null
    private var returnPosterId: String? = null
    private var returnPosterPosition = RecyclerView.NO_POSITION
    private var returnPosterLayout: android.os.Parcelable? = null
    // Per-row, focusable upward shortcuts drawn in the unused edge of the
    // search grid. No poster data or row order is mutated.
    private var rowJumpRail: FrameLayout? = null
    private val rowJumpArrows = mutableMapOf<Int, TextView>()
    private var rowJumpRefreshQueued = false
    private var rowJumpResumePosition = RecyclerView.NO_POSITION
    private var rowJumpResumeIdentity: String? = null
    private var rowJumpResumeLayout: android.os.Parcelable? = null

    private val appAdapter by lazy {
        AppAdapter().apply {
            onMovieKeyListener = { _, event -> handleSearchPosterKey(event) }
            onTvShowKeyListener = { _, event -> handleSearchPosterKey(event) }
            onMovieClickListener = { movie ->
                rememberPoster(movie.id, "film")
                switchProviderIfNeeded(movie.providerName, movie.providerEndpoint)
                findNavController().navigate(
                    SearchTvFragmentDirections.actionSearchToMovie(id = movie.id)
                )
            }
            onTvShowClickListener = { tvShow ->
                rememberPoster(tvShow.id, "series")
                switchProviderIfNeeded(tvShow.providerName, tvShow.providerEndpoint)
                findNavController().navigate(
                    SearchTvFragmentDirections.actionSearchToTvShow(
                        id = tvShow.id,
                        poster = tvShow.poster,
                        banner = tvShow.banner,
                    )
                )
            }
        }
    }

    private val actorSuggestionsAdapter by lazy {
        AppAdapter().apply {
            onPeopleClickListener = { people -> selectActor(people) }
        }
    }

    private val directorSuggestionsAdapter by lazy {
        AppAdapter().apply {
            onPeopleClickListener = { people -> selectDirector(people) }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        // Mantiene la scocca crash-safe introdotta dopo il crash della ricerca TV.
        // Non reinserire qui il vecchio layout complesso con filtri/Spinner statici:
        // i controlli avanzati devono continuare a nascere solo dopo il primo frame.
        return inflater.inflate(R.layout.fragment_search_tv_safe, container, false)
    }

    private var restoringSearchText = true

    private fun restoreSearchText() {
        val input = etSearch
        val value = SearchFilterPersistence.readText(requireContext())
        restoringSearchText = true
        input.isSaveEnabled = false
        if (input.text?.toString() != value) {
            input.setText(value)
            input.setSelection(value.length)
        }
        restoringSearchText = false
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        rootView = view

        try {
            bindBaseViews(view)
            initializeBaseSearch()
            installNavigationFocusRouting()
        } catch (error: Throwable) {
            Log.e(TAG, "Base TV search shell failed", error)
            showSafeToast("Cerca: apertura base non riuscita")
            return
        }

        // Mostra prima la pagina stabile, poi inizializza i sottosistemi separatamente.
        // Database/ViewModel, filtri e voce NON devono tornare nel percorso di inflation.
        val owner = viewLifecycleOwner
        view.post {
            // Opening the Search menu must never run stale callbacks belonging
            // to a view that Navigation has already destroyed.
            if (!isAdded || owner.lifecycle.currentState == Lifecycle.State.DESTROYED ||
                view !== this.view) return@post
            fun initStep(name: String, action: () -> Unit) {
                try {
                    if (owner.lifecycle.currentState != Lifecycle.State.DESTROYED) action()
                } catch (error: Exception) {
                    Log.e(TAG, "LAB155 search entry stage failed: $name", error)
                }
            }
            initStep("advanced-filter-shell") { buildAdvancedFiltersSafely() }
            initStep("viewmodel-and-collectors") { createViewModelSafely() }
            initStep("saved-filters") { restorePersistedFiltersSafely(); syncFilterControls() }
            initStep("remote-control") { initializeScrollableHeader() }
            initStep("grid-measurement") { updateGridTopPadding() }
            initStep("initial-focus") {
                // Opening the app's Search menu must not open Android TV's
                // keyboard automatically. Start at the user-approved X control.
                if (returnPosterId == null && this.view === view &&
                    (activity as? MainTvActivity)?.hasRememberedPoster(this) != true) etSearch.requestFocus()
            }
        }
    }

    private fun syncFilterControls() {
        val enabled = UserPreferences.searchFiltersEnabled
        listOfNotNull(quickAll, quickCountry, quickGenre, quickAudio, quickDate, quickCollection,
            quickPlatform, quickYear, dropdownArrow).forEach {
            it.visibility = if (enabled) View.VISIBLE else View.GONE
        }
        if (!enabled) {
            isGlobalSearchChecked = false
            searchViewModel?.tvGlobalSelection = false
            searchViewModel?.stopAvailabilityMaintenance()
            setFilterPanelExpanded(false, false)
            if (this::btnSearchVoice.isInitialized) btnSearchVoice.nextFocusRightId = btnSearchVoice.id
        } else if (this::btnSearchVoice.isInitialized) {
            quickAll?.let { btnSearchVoice.nextFocusRightId = it.id }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!restoringSearchText) restoreSearchText()
        if (this::etSearch.isInitialized) syncFilterControls()
        if (isGlobalSearchChecked) searchViewModel?.startAvailabilityMaintenance(
            UserPreferences.currentProvider?.language ?: "it"
        )
    }

    override fun onPause() {
        searchViewModel?.stopAvailabilityMaintenance()
        savePersistedFiltersSafely()
        super.onPause()
    }

    override fun onDestroyView() {
        restoringSearchText = true
        FocusTrailerPreview.stopActive()
        actorSearchJob?.cancel()
        directorSearchJob?.cancel()
        voiceHelper?.stopRecognition()
        voiceHelper = null
        actorSuggestionsGrid = null
        directorSuggestionsGrid = null
        actorFallbackSuggestions = null
        directorFallbackSuggestions = null
        actorEdit = null
        directorEdit = null
        typeSelector = null
        italianSelector = null
        yearSelector = null
        genreSelector = null
        fromSelector = null
        toSelector = null
        platformSelector = null
        countrySelector = null
        navigationFocusObserver?.let { observer ->
            val tree = rootView.rootView.viewTreeObserver
            if (tree.isAlive) tree.removeOnGlobalFocusChangeListener(observer)
        }
        navigationFocusObserver = null
        filterPanelScroll = null
        filterActionRow = null
        filterPanelBody = null
        btnApplyFilters = null
        btnResetFilters = null
        filterFocusSentinel = null
        rowJumpArrows.clear()
        rowJumpRefreshQueued = false
        rowJumpRail = null
        super.onDestroyView()
    }

    private fun bindBaseViews(view: View) {
        vgvSearch = view.findViewById(R.id.vgv_search_safe)
        pbSearch = view.findViewById(R.id.pb_search_safe)
        tvIndexProgress = view.findViewById(R.id.tv_index_progress_safe)
        searchHeader = view.findViewById(R.id.search_header_safe)
        etSearch = view.findViewById(R.id.et_search_safe)
        btnSearchClear = view.findViewById(R.id.btn_search_clear_safe)
        btnSearchVoice = view.findViewById(R.id.btn_search_voice_safe)
        llGlobalSearch = view.findViewById(R.id.ll_global_search_safe)
        ivGlobalSearchSwitch = view.findViewById(R.id.iv_global_search_switch_safe)
        filterContainer = view.findViewById(R.id.filter_container_safe)
        rowJumpRail = view.findViewById(R.id.search_row_jump_rail)
    }

    private fun installNavigationFocusRouting() {
        // When the remote enters from the *external* left sidebar, focus X,
        // rather than activating the editable query and keyboard immediately.
        val observer = ViewTreeObserver.OnGlobalFocusChangeListener { from, to ->
            if (!isAdded || to !== etSearch || from == null) return@OnGlobalFocusChangeListener
            val nav = requireActivity().findViewById<View>(R.id.nav_main) ?: return@OnGlobalFocusChangeListener
            var current: View? = from
            while (current != null) {
                if (current === nav) {
                    etSearch.post { if (isAdded && etSearch.hasFocus()) etSearch.selectAll() }
                    break
                }
                current = current.parent as? View
            }
        }
        rootView.rootView.viewTreeObserver.addOnGlobalFocusChangeListener(observer)
        navigationFocusObserver = observer
    }

    private fun initializeBaseSearch() {
        val isIptv = UserPreferences.currentProvider is IptvProvider
        etSearch.hint = getString(
            if (isIptv) R.string.search_input_hint_iptv else R.string.search_input_hint
        )

        llGlobalSearch.setBackgroundResource(R.drawable.bg_filter_control_tv)
        llGlobalSearch.setOnFocusChangeListener { _, focused ->
            (llGlobalSearch.getChildAt(0) as? TextView)?.setTextColor(
                if (focused) Color.rgb(22, 43, 64) else Color.WHITE
            )
        }
        btnSearchClear.setOnFocusChangeListener { _, focused ->
            btnSearchClear.setColorFilter(
                if (focused) Color.rgb(22, 43, 64) else Color.WHITE
            )
        }
        btnSearchVoice.setOnFocusChangeListener { _, focused ->
            btnSearchVoice.setColorFilter(
                if (focused) Color.rgb(22, 43, 64) else Color.WHITE
            )
        }
        llGlobalSearch.setOnClickListener {
            isGlobalSearchChecked = !isGlobalSearchChecked
            searchViewModel?.tvGlobalSelection = isGlobalSearchChecked
            if (isGlobalSearchChecked) searchViewModel?.startAvailabilityMaintenance("it")
            else searchViewModel?.stopAvailabilityMaintenance()
            updateGlobalSwitch()
            savePersistedFiltersSafely()
        }

        etSearch.setOnEditorActionListener { _, actionId, event ->
            val submitAction = actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEND ||
                actionId == EditorInfo.IME_ACTION_NEXT || actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_NULL
            val submitKey = event?.action == KeyEvent.ACTION_DOWN &&
                (event.keyCode == KeyEvent.KEYCODE_ENTER ||
                    event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
            if (submitAction || submitKey) submitSearch() else false
        }

        // LAB187: the whole search field highlights, not only the cursor.
        etSearch.setOnFocusChangeListener { _, focused ->
            rootView.findViewById<View>(R.id.cl_search_safe)?.isActivated = focused
            etSearch.setTextColor(if (focused) Color.rgb(22, 43, 64) else Color.WHITE)
            etSearch.setHintTextColor(if (focused) Color.rgb(64, 91, 110)
                else Color.rgb(170, 176, 187))
            etSearch.isCursorVisible = focused
        }

        etSearch.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_SEARCH -> submitSearch()
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (!filterPanelExpanded &&
                        Lab187RemoteFocusPolicy.action(
                            Lab187RemoteFocusPolicy.Route.SEARCH_UP,
                            false, appAdapter.itemCount > 0
                        ) == Lab187RemoteFocusPolicy.Action.EXPAND_KEEP_SEARCH) {
                        setFilterPanelExpanded(true, true)
                        true
                    } else false
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> exitFiltersDownToPosterWall()
                KeyEvent.KEYCODE_BACK -> focusSearchContent()
                else -> false
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (!restoringSearchText && isAdded) SearchFilterPersistence.saveText(requireContext(), s?.toString().orEmpty())
                    if (s.isNullOrBlank()) {
                    val hint = if (UserPreferences.currentProvider is IptvProvider) {
                        R.string.search_input_hint_iptv
                    } else {
                        R.string.search_input_hint
                    }
                    etSearch.hint = getString(hint)
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })

        btnSearchClear.setOnClickListener {
            etSearch.setText("")
            searchViewModel?.clearActorSelection()
            submitSearch()
        }

        // Il sottosistema vocale non viene costruito entrando nella pagina.
        btnSearchVoice.setOnClickListener { startVoiceSearch() }

        vgvSearch.apply {
            // Restore the native wall columns BEFORE the first adapter/layout frame.
            // LAB153 initialized at 1 column, occasionally expanding a single
            // poster to almost the full TV width when navigating back.
            currentGridColumns = preferredColumns(6)
            setNumColumns(currentGridColumns)
            adapter = appAdapter.apply {
                stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
            }
            setItemSpacing(resources.getDimension(R.dimen.search_spacing).toInt())
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    refreshRowJumpArrows()
                }
            })
            addOnChildViewHolderSelectedListener(object : OnChildViewHolderSelectedListener() {
                override fun onChildViewHolderSelected(
                    parent: RecyclerView,
                    child: RecyclerView.ViewHolder?,
                    position: Int,
                    subposition: Int,
                ) {
                    if (position !in appAdapter.items.indices) return
                    if (position < currentGridColumns) {
                        child?.itemView?.nextFocusUpId = etSearch.id
                    }
                    refreshRowJumpArrows()
                }

                override fun onChildViewHolderSelectedAndPositioned(
                    parent: RecyclerView, child: RecyclerView.ViewHolder?, position: Int, subposition: Int
                ) {
                    if (position !in appAdapter.items.indices) return
                    when (child) {
                        is MovieViewHolder -> child.resumeFocusedTrailerPreview()
                        is TvShowViewHolder -> child.resumeFocusedTrailerPreview()
                    }
                }
            })
        }
    }

    private fun createViewModelSafely() {
        try {
            if (searchViewModel == null) {
                val database = AppDatabase.getInstance(requireContext())
                val factory = object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        if (!modelClass.isAssignableFrom(SearchViewModel::class.java)) {
                            throw IllegalArgumentException("Unknown ViewModel ${modelClass.name}")
                        }
                        return SearchViewModel(database, requireContext().applicationContext) as T
                    }
                }
                // Keep search results and pagination for the TV activity's session,
                // even when a navigation item creates a fresh fragment.
                searchViewModel = ViewModelProvider(requireActivity(), factory)
                    .get("vision-tv-search-session", SearchViewModel::class.java)
            }
            // Render the last complete page immediately even if an append is in flight.
            when (val retained = searchViewModel?.tvLastDisplayed) {
                is State.SuccessSearching -> displaySearch(retained.results, retained.hasMore)
                is State.SuccessGlobalSearching -> displayGlobalSearch(retained.catalog.posters, retained.hasMore)
                else -> Unit
            }
            // Each new view has its own lifecycle collectors.
            collectSearchStateSafely()
            collectActorSuggestionsSafely()
            collectDirectorSuggestionsSafely()
            collectIndexProgressSafely()
            if (isGlobalSearchChecked) searchViewModel?.startAvailabilityMaintenance(
                UserPreferences.currentProvider?.language ?: "it"
            )
        } catch (error: Exception) {
            Log.e(TAG, "LAB155 Search ViewModel/collector binding failed", error)
            showSafeToast("Cerca aperta, motore temporaneamente non disponibile")
        }
    }

    private fun collectIndexProgressSafely() {
        val vm = searchViewModel ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            vm.availabilityProgress
                .flowWithLifecycle(viewLifecycleOwner.lifecycle, Lifecycle.State.STARTED)
                .collect { progress ->
                    tvIndexProgress.visibility =
                        if (progress.providerTotal > 0) View.VISIBLE else View.GONE
                    tvIndexProgress.text = progress.description
                }
        }
    }

    private fun collectSearchStateSafely() {
        val vm = searchViewModel ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                vm.state
                    .flowWithLifecycle(viewLifecycleOwner.lifecycle, Lifecycle.State.STARTED)
                    .collect { state ->
                        try {
                            when (state) {
                                is State.Searching, is State.GlobalSearching -> {
                                    vm.tvLastDisplayed = null
                                    FocusTrailerPreview.stopActive()
                                    appAdapter.submitList(emptyList())
                                    pbSearch.visibility = View.VISIBLE
                                    appAdapter.isLoading = false
                                    appAdapter.setOnLoadMoreListener(null)
                                }
                                is State.SearchingMore -> appAdapter.isLoading = true
                                is State.SuccessSearching -> {
                                    vm.tvLastDisplayed = state
                                    pbSearch.visibility = View.GONE
                                    appAdapter.isLoading = false
                                    displaySearch(state.results, state.hasMore)
                                }
                                is State.SuccessGlobalSearching -> {
                                    vm.tvLastDisplayed = state
                                    pbSearch.visibility = View.GONE
                                    appAdapter.isLoading = false
                                    displayGlobalSearch(state.catalog.posters, state.hasMore)
                                    if (state.indexPartial && !hasShownPartialIndexNotice) {
                                        hasShownPartialIndexNotice = true
                                        showSafeToast("Catalogo dei provider in indicizzazione: risultati confermati, ma ancora parziali")
                                    }
                                }
                                is State.FailedSearching -> {
                                    pbSearch.visibility = View.GONE
                                    appAdapter.isLoading = false
                                    showSafeToast(
                                        state.error.message?.takeIf { it.isNotBlank() }
                                            ?: "Ricerca non riuscita"
                                    )
                                }
                            }
                        } catch (uiError: Throwable) {
                            Log.e(TAG, "Rendering search state failed", uiError)
                            pbSearch.visibility = View.GONE
                            showSafeToast("Cerca resta aperta: errore nella visualizzazione dei risultati")
                        }
                    }
            } catch (collectorError: Throwable) {
                Log.e(TAG, "Search state collector failed", collectorError)
                pbSearch.visibility = View.GONE
                showSafeToast("Cerca resta aperta: errore del motore risultati")
            }
        }
    }

    private fun collectActorSuggestionsSafely() {
        val vm = searchViewModel ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                vm.actorSuggestions
                    .flowWithLifecycle(viewLifecycleOwner.lifecycle, Lifecycle.State.STARTED)
                    .collect { displayActorSuggestions(it) }
            } catch (error: Throwable) {
                Log.e(TAG, "Actor suggestions collector failed", error)
            }
        }
    }

    private fun collectDirectorSuggestionsSafely() {
        val vm = searchViewModel ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                vm.directorSuggestions
                    .flowWithLifecycle(viewLifecycleOwner.lifecycle, Lifecycle.State.STARTED)
                    .collect { displayDirectorSuggestions(it) }
            } catch (error: Throwable) {
                Log.e(TAG, "Director suggestions collector failed", error)
            }
        }
    }

    private fun buildAdvancedFiltersSafely() {
        if (filterContainer.childCount > 0) return
        try {
            val panel = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(5), dp(10), dp(4))
                setBackgroundResource(R.drawable.bg_filter_panel_tv)
            }
            filterPanelBody = panel
            val dropdown = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_filter_panel_tv)
            }
            filterContainer.addView(dropdown, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // Keep all original filter widgets inside a height-limited scroll
            // viewport. Suggestions scroll inside the dropdown rather than
            // pushing Apply/Reset below the TV edge.
            val scroll = object : ScrollView(requireContext()) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val maxHeight = minOf((rootView.height * 0.54f).toInt().coerceAtLeast(dp(170)), dp(315))
                    super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(
                        maxHeight, View.MeasureSpec.AT_MOST))
                }
            }.apply {
                isFillViewport = false
                isVerticalScrollBarEnabled = false
                clipToPadding = false
                descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            }
            filterPanelScroll = scroll
            dropdown.addView(scroll, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            scroll.addView(panel, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            // TV only: search bar + clear + mic + Ricerca globale now belong to the same box.
            val searchBar = etSearch.parent as? View
            (searchBar?.parent as? ViewGroup)?.removeView(searchBar)
            // Keep the original search box intact; place it in the dropdown's bottom lip.
            (llGlobalSearch.parent as? ViewGroup)?.removeView(llGlobalSearch)
            panel.addView(
                llGlobalSearch,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(3) },
            )

            // LAB157: only presentation labels removed; every selector remains.
            val typeValues = listOf(
                AdvancedSearchFilters.ContentType.ALL,
                AdvancedSearchFilters.ContentType.MOVIE,
                AdvancedSearchFilters.ContentType.TV,
                AdvancedSearchFilters.ContentType.CARTOON,
                AdvancedSearchFilters.ContentType.ANIME,
                AdvancedSearchFilters.ContentType.LIVE_TV,
            )
            typeSelector = makeSelector("Tipo", typeValues) {
                when (it) {
                    AdvancedSearchFilters.ContentType.ALL -> "Tutti"
                    AdvancedSearchFilters.ContentType.MOVIE -> "Film"
                    AdvancedSearchFilters.ContentType.TV -> "Serie"
                    AdvancedSearchFilters.ContentType.CARTOON -> "Cartoni"
                    AdvancedSearchFilters.ContentType.ANIME -> "Anime"
                    AdvancedSearchFilters.ContentType.LIVE_TV -> "TV"
                }
            }
            italianSelector = makeSelector(
                "Versione audio",
                AdvancedSearchFilters.ItalianFilter.entries.toList(),
            ) { it.label }
            val currentYear = Calendar.getInstance().get(Calendar.YEAR).coerceAtLeast(2026)
            val yearValues: List<Int?> = listOf<Int?>(null) + (currentYear downTo 1888).map { it }
            yearSelector = makeSelector("Anno", yearValues) { it?.toString() ?: "Tutti" }
            genreSelector = makeSelector("Genere", AdvancedSearchFilters.GenreFilter.entries.toList()) { it.label }
            genreSelector?.setLongPressAction { showMultiGenrePicker() }

            // LAB190: the single year belongs to the quick icon bar.
            // Hidden original selectors remain the authoritative filter state.

            fromSelector = makeSelector("Dal", yearValues) { it?.toString() ?: "Tutti" }
            toSelector = makeSelector("Al", yearValues) { it?.toString() ?: "Tutti" }
            val secondRow = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(2), 0, 0)
            }
            panel.addView(secondRow)
            addSelectorToRow(secondRow, fromSelector)
            addSelectorToRow(secondRow, toSelector)

            // Keep the year interval on one dedicated row; both people fields
            // share the following row, rather than crowding unrelated selectors.
            val peopleRow = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(2), 0, 0)
            }
            panel.addView(peopleRow)
            val actorColumn = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            peopleRow.addView(
                actorColumn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5) },
            )
            actorColumn.addView(makeLabel("Attore", 12f, false, Color.rgb(169, 178, 194)))
            val actorRow = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            actorColumn.addView(actorRow)
            actorEdit = EditText(requireContext()).apply {
                id = View.generateViewId()
                isSingleLine = true
                hint = "Scrivi almeno 2 lettere"
                setHintTextColor(Color.rgb(150, 158, 172))
                setTextColor(Color.WHITE)
                textSize = 15f
                setPadding(dp(12), 0, dp(12), 0)
                setBackgroundResource(R.drawable.bg_filter_control_tv)
                setOnFocusChangeListener { _, focused ->
                    setTextColor(if (focused) Color.rgb(22, 43, 64) else Color.WHITE)
                    setHintTextColor(if (focused) Color.rgb(64, 91, 110)
                        else Color.rgb(150, 158, 172))
                    if (focused) revealSearchHeader()
                }
            }
            actorRow.addView(actorEdit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(35)))
            setupActorTextSearch()
            addActorSuggestionsSurface(panel)

            // Sorting is intentionally absent from advanced filters: the
            // bottom-lip button owns the complete, mutually exclusive choice.
            platformSelector = makeSelector(
                "Piattaforma",
                AdvancedSearchFilters.PlatformFilter.entries.toList(),
            ) { it.label }

            // LAB190: platform belongs to the icon bar, not the advanced drawer.

            val directorColumn = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            peopleRow.addView(
                directorColumn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(5) },
            )
            directorColumn.addView(makeLabel("Regista", 12f, false, Color.rgb(169, 178, 194)))
            val directorRow = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            directorColumn.addView(directorRow)
            directorEdit = EditText(requireContext()).apply {
                id = View.generateViewId()
                isSingleLine = true
                hint = "Scrivi almeno 2 lettere"
                setHintTextColor(Color.rgb(150, 158, 172))
                setTextColor(Color.WHITE)
                textSize = 15f
                setPadding(dp(12), 0, dp(12), 0)
                setBackgroundResource(R.drawable.bg_filter_control_tv)
                setOnFocusChangeListener { _, focused ->
                    setTextColor(if (focused) Color.rgb(22, 43, 64) else Color.WHITE)
                    setHintTextColor(if (focused) Color.rgb(64, 91, 110)
                        else Color.rgb(150, 158, 172))
                    if (focused) revealSearchHeader()
                }
            }
            directorRow.addView(directorEdit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(35)))
            setupDirectorTextSearch()
            addDirectorSuggestionsSurface(panel)

            countrySelector = makeSelector("Paese di produzione", AdvancedSearchFilters.CountryFilter.entries.toList()) { it.label }
            val actions = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(1), dp(10), dp(1))
            }
            // LAB189: Country belongs exclusively to the quickbar.
            // The original selector is retained as a shared, nonduplicated state holder.
            btnResetFilters = makeActionButton("Azzera", primary = false).also { button ->
                actions.addView(
                    button,
                    LinearLayout.LayoutParams(dp(125), dp(37)).apply { marginEnd = dp(7) },
                )
                button.setOnClickListener { resetFilters() }
                button.setOnFocusChangeListener { _, hasFocus -> if (hasFocus) revealSearchHeader() }
            }
            btnApplyFilters = makeActionButton("Applica filtri", primary = true).also { button ->
                actions.addView(button, LinearLayout.LayoutParams(dp(162), dp(37)))
                button.setOnClickListener { submitSearch() }
                button.setOnFocusChangeListener { _, hasFocus -> if (hasFocus) revealSearchHeader() }
            }

            // Pin Apply/Reset below the scrolling form so neither can be
            // clipped when both actor/director suggestions are expanded.
            filterActionRow = actions
            dropdown.addView(actions, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(59)))

            // Always-visible bottom lip. The filters above are still the exact
            // existing components with unchanged labels and arrangement.
            val lip = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(2), dp(8), dp(3))
            }
            dropdown.addView(lip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            searchBar?.let {
                lip.addView(it, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(3) })
            }
            fun quickIcon(icon: Int, description: String, callback: () -> Unit): TextView =
                makeActionButton("", primary = false).apply {
                    val glyph = androidx.core.content.ContextCompat.getDrawable(requireContext(), icon)?.mutate()
                    val mutedBlue = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.vision_card_metadata)
                    glyph?.setTint(if (hasFocus()) Color.rgb(22,43,64) else mutedBlue)
                    // Draw as a regular TextView compound drawable, not a foreground.
                    // Explicit bounds and equal horizontal insets keep the icon visible
                    // and centered independently of the TV's foreground rendering.
                    val iconSize = dp(24)
                    val inset = (dp(40) - iconSize) / 2
                    glyph?.setBounds(0, 0, iconSize, iconSize)
                    setCompoundDrawables(glyph, null, null, null)
                    includeFontPadding = false
                    gravity = android.view.Gravity.CENTER
                    var label: android.widget.PopupWindow? = null
                    setOnFocusChangeListener { button, focused ->
                        label?.dismiss()
                        label = null
                        glyph?.setTint(if (focused) Color.rgb(22,43,64) else mutedBlue)
                        button.invalidate()
                        if (focused && button.isShown) {
                            val caption = TextView(requireContext()).apply {
                                text = button.contentDescription
                                setTextColor(Color.WHITE)
                                textSize = 12f
                                setPadding(dp(10),dp(5),dp(10),dp(5))
                                background = android.graphics.drawable.GradientDrawable().apply {
                                    setColor(Color.rgb(28,38,51)); cornerRadius = dp(6).toFloat()
                                }
                            }
                            label = android.widget.PopupWindow(caption,
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
                                isTouchable = false
                                showAsDropDown(button, 0, dp(4))
                            }
                        }
                    }
                    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) = Unit
                        override fun onViewDetachedFromWindow(v: View) { label?.dismiss(); label = null }
                    })
                    textSize = 21f
                    setSingleLine(true)
                    contentDescription = description
                    setPadding(inset, 0, inset, 0)
                    setOnClickListener { callback() }
                    lip.addView(this, LinearLayout.LayoutParams(dp(40), dp(39)).apply {
                        marginEnd = dp(2)
                    })
                }
            // LAB190: eight compact icon-only quick filters on ONE TV row.
            // Labels and selected values are available through contentDescription
            // and in their proper accessible, DPAD-operated selection dialogs.
            quickAll = quickIcon(R.drawable.ic_vision_filter_content, "Tipo di contenuto") { openUnifiedTypeMenu() }
            quickCountry = quickIcon(R.drawable.ic_vision_filter_country, "Paese di produzione") { openQuickCountryMenu() }
            quickGenre = quickIcon(R.drawable.ic_vision_filter_genre, "Genere") { showMultiGenrePicker() }
            quickAudio = quickIcon(R.drawable.ic_vision_filter_audio, "Versione audio") { openQuickAudioMenu() }
            quickDate = quickIcon(R.drawable.ic_vision_filter_sort, "Ordina i risultati") { openUnifiedSortMenu() }
            quickCollection = quickIcon(R.drawable.ic_vision_filter_collection, "Collezioni") { openCollectionMenu() }
            quickPlatform = quickIcon(R.drawable.ic_vision_filter_platform, "Piattaforma") { openQuickPlatformMenu() }
            quickYear = quickIcon(R.drawable.ic_vision_filter_year, "Anno") { openQuickYearMenu() }
            dropdownArrow = TextView(requireContext()).apply {
                id = View.generateViewId()
                textSize = 30f
                gravity = android.view.Gravity.CENTER
                setTextColor(Color.WHITE)
                isFocusable = true
                isClickable = true
                // Free arrow glyph: touch/focus hit target but NO visible surrounding button.
                setOnClickListener {
                    val opening = !filterPanelExpanded
                    setFilterPanelExpanded(opening, true)
                    if (!opening && appAdapter.itemCount > 0 &&
                        Lab159DrawerFocusPolicy.mayExit(Lab159DrawerFocusPolicy.Border.RIGHT, arrowActivated = true)) {
                        vgvSearch.post { if (isAdded && !filterPanelExpanded) vgvSearch.requestFocus() }
                    }
                }
                setOnKeyListener { _, keyCode, event ->
                    if (event.action != KeyEvent.ACTION_DOWN) false
                    else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) true
                    else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                        exitFiltersDownToPosterWall()
                    } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP && !filterPanelExpanded) {
                        setFilterPanelExpanded(true, true)
                        true
                    } else false
                }
                background = null
                setOnFocusChangeListener { _, focused ->
                    setTextColor(if (focused) Color.WHITE else Color.LTGRAY)
                    alpha = if (focused) 1f else 0.72f
                }
                lip.addView(this, LinearLayout.LayoutParams(dp(30), dp(44)))
            }
            updateQuickBar()
            configureFilterFocus()
            searchHeader.post {
                setFilterPanelExpanded(false, false)
                updateGridTopPadding()
            }
        } catch (error: Throwable) {
            Log.e(TAG, "Advanced filter panel failed", error)
            filterContainer.removeAllViews()
            val fallback = makeActionButton("Ricerca base disponibile — filtri non caricati", primary = false)
            fallback.isClickable = false
            filterContainer.addView(
                fallback,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)),
            )
            showSafeToast("Cerca è aperta; i filtri avanzati non sono stati caricati")
        }
    }

    private fun configureFilterFocus() {
        val type = typeSelector ?: return
        val italian = italianSelector ?: return
        val year = yearSelector ?: return
        val genre = genreSelector ?: return
        val from = fromSelector ?: return
        val to = toSelector ?: return
        val platform = platformSelector ?: return
        val actor = actorEdit ?: return
        val director = directorEdit ?: return
        val country = countrySelector ?: return
        val reset = btnResetFilters ?: return
        val apply = btnApplyFilters ?: return
        val all = quickAll ?: return
        val sort = quickDate ?: return
        val arrow = dropdownArrow ?: return

        // LAB159: one complete, bidirectional focus graph. The body and the
        // bottom lip are part of the SAME drawer, not separate focus islands.
        // Left exits into the native sidebar; up and right are sealed borders.
        val sidebar = R.id.nav_main
        llGlobalSearch.nextFocusDownId = from.viewId
        llGlobalSearch.nextFocusUpId = llGlobalSearch.id
        llGlobalSearch.nextFocusRightId = llGlobalSearch.id
        llGlobalSearch.nextFocusLeftId = sidebar
        llGlobalSearch.setOnKeyListener { _, code, event ->
            event.action == KeyEvent.ACTION_DOWN && filterPanelExpanded &&
                ((code == KeyEvent.KEYCODE_DPAD_UP &&
                    !Lab159DrawerFocusPolicy.mayExit(Lab159DrawerFocusPolicy.Border.TOP)) ||
                 (code == KeyEvent.KEYCODE_DPAD_RIGHT &&
                    !Lab159DrawerFocusPolicy.mayExit(Lab159DrawerFocusPolicy.Border.RIGHT)))
        }

        from.setNextFocus(left = sidebar, right = to.viewId,
            up = llGlobalSearch.id, down = actor.id)
        to.setNextFocus(left = from.viewId, right = to.viewId,
            up = llGlobalSearch.id, down = director.id)
        actor.nextFocusLeftId = sidebar
        actor.nextFocusRightId = director.id
        actor.nextFocusUpId = from.viewId
        actor.nextFocusDownId = reset.id
        director.nextFocusLeftId = actor.id
        director.nextFocusRightId = director.id
        director.nextFocusUpId = to.viewId
        director.nextFocusDownId = apply.id
        reset.nextFocusUpId = actor.id
        reset.nextFocusLeftId = sidebar
        reset.nextFocusRightId = apply.id
        reset.nextFocusDownId = all.id
        apply.nextFocusUpId = director.id
        apply.nextFocusLeftId = reset.id
        apply.nextFocusRightId = apply.id
        apply.nextFocusDownId = sort.id

        // The pinned lower row must be fully traversable before the poster wall.
        etSearch.nextFocusLeftId = sidebar
        etSearch.nextFocusRightId = btnSearchVoice.id
        etSearch.nextFocusUpId = reset.id
        etSearch.nextFocusDownId = vgvSearch.id
        btnSearchClear.nextFocusLeftId = sidebar
        btnSearchClear.nextFocusRightId = etSearch.id
        btnSearchClear.nextFocusUpId = reset.id
        btnSearchClear.nextFocusDownId = vgvSearch.id
        btnSearchVoice.nextFocusLeftId = etSearch.id
        btnSearchVoice.nextFocusRightId = all.id
        btnSearchVoice.nextFocusUpId = reset.id
        btnSearchVoice.nextFocusDownId = vgvSearch.id

        val bottom = listOfNotNull(all, quickCountry, quickGenre, quickAudio,
            sort, quickCollection, quickPlatform, quickYear, arrow)
        bottom.forEachIndexed { index, view ->
            view.nextFocusLeftId = if (index == 0) btnSearchVoice.id else bottom[index - 1].id
            view.nextFocusRightId = if (index == bottom.lastIndex) view.id else bottom[index + 1].id
            view.nextFocusDownId = vgvSearch.id
            view.nextFocusUpId = if (index <= 1) reset.id else apply.id
            // Every quick control, including the far-right chevron, opens the
            // advanced drawer on UP without moving focus to a hidden widget.
            view.setOnKeyListener { _, code, event ->
                if (event.action != KeyEvent.ACTION_DOWN) false
                else if (code == KeyEvent.KEYCODE_DPAD_UP && !filterPanelExpanded) {
                    setFilterPanelExpanded(true, true)
                    true
                } else if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                    exitFiltersDownToPosterWall()
                } else code == KeyEvent.KEYCODE_DPAD_RIGHT && index == bottom.lastIndex
            }
        }
        // LAB189: DOWN from either footer action closes the advanced
        // panel and returns focus to the existing poster-wall position.
        val footerActionKeys = View.OnKeyListener { view, code, event ->
            if (event.action != KeyEvent.ACTION_DOWN || !filterPanelExpanded) false
            else if (code == KeyEvent.KEYCODE_DPAD_DOWN) exitFiltersDownToPosterWall()
            else code == KeyEvent.KEYCODE_DPAD_RIGHT && view === apply &&
                !Lab159DrawerFocusPolicy.mayExit(Lab159DrawerFocusPolicy.Border.RIGHT)
        }
        apply.setOnKeyListener(footerActionKeys)
        reset.setOnKeyListener(footerActionKeys)
        // Editable person fields keep their suggestions on DOWN, but never
        // leak to the poster wall on RIGHT and remain reachable in reverse.
        actor.setOnKeyListener { _, code, event ->
            if (event.action != KeyEvent.ACTION_DOWN || !filterPanelExpanded) false
            else when (code) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> director.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> to.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> focusPersonCircle(actorSuggestionsGrid)
                else -> false
            }
        }
        director.setOnKeyListener { _, code, event ->
            if (event.action != KeyEvent.ACTION_DOWN || !filterPanelExpanded) false
            else when (code) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> true
                KeyEvent.KEYCODE_DPAD_LEFT -> actor.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> focusPersonCircle(directorSuggestionsGrid)
                else -> false
            }
        }
        // Preserve the UP/RIGHT listeners installed above: replacing them with
        // exitDown would silently disable opening the drawer on most controls.
        val searchActionKeys = View.OnKeyListener { _, code, event ->
            if (event.action != KeyEvent.ACTION_DOWN) false
            else when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (!filterPanelExpanded) {
                        setFilterPanelExpanded(true, true)
                        true
                    } else false
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> exitFiltersDownToPosterWall()
                else -> false
            }
        }
        btnSearchClear.setOnKeyListener(searchActionKeys)
        btnSearchVoice.setOnKeyListener(searchActionKeys)
        vgvSearch.nextFocusUpId = etSearch.id
    }

    private fun setupActorTextSearch() {
        val edit = actorEdit ?: return
        edit.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (suppressActorTextChange) return
                actorSearchJob?.cancel()
                searchViewModel?.clearActorSelection()
                val value = s?.toString().orEmpty().trim()
                if (value.length < 2) {
                    searchViewModel?.clearActorSuggestions()
                    displayActorSuggestions(emptyList())
                    return
                }
                actorSearchJob = viewLifecycleOwner.lifecycleScope.launch {
                    delay(300)
                    searchViewModel?.searchActors(value)
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })

        edit.setOnEditorActionListener { _, actionId, event ->
            val submit = actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event?.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER)
            if (submit) {
                triggerActorSearch()
                hideKeyboard()
                true
            } else false
        }
    }

    private fun focusPersonCircle(grid: HorizontalGridView?): Boolean {
        if (!isAdded || grid == null || grid.visibility != View.VISIBLE ||
            (grid.adapter?.itemCount ?: 0) == 0) return false
        hideKeyboard()
        val scroller = filterPanelScroll
        scroller?.smoothScrollTo(0, (grid.bottom - (scroller.height - dp(20))).coerceAtLeast(0))
        grid.setSelectedPosition(0)
        grid.post {
            if (isAdded && grid.visibility == View.VISIBLE) {
                val first = grid.findViewHolderForAdapterPosition(0)?.itemView
                if (first?.requestFocus() != true) grid.requestFocus()
            }
        }
        return true
    }

    private fun configurePersonCircleNavigation(
        grid: HorizontalGridView,
        edit: EditText,
        nextId: () -> Int,
    ) {
        grid.isFocusable = true
        grid.isFocusableInTouchMode = true
        grid.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        grid.setNumRows(1)
        grid.addOnChildViewHolderSelectedListener(object : OnChildViewHolderSelectedListener() {
            override fun onChildViewHolderSelected(
                parent: RecyclerView,
                child: RecyclerView.ViewHolder?,
                position: Int,
                subposition: Int,
            ) {
                child?.itemView?.apply {
                    nextFocusUpId = edit.id
                    nextFocusDownId = nextId()
                    setOnKeyListener { _, code, event ->
                        if (event.action != KeyEvent.ACTION_DOWN) false
                        else when (code) {
                            KeyEvent.KEYCODE_DPAD_UP -> edit.requestFocus()
                            KeyEvent.KEYCODE_DPAD_DOWN ->
                                parent.rootView.findViewById<View>(nextId())?.requestFocus() == true
                            KeyEvent.KEYCODE_DPAD_RIGHT ->
                                position == (parent.adapter?.itemCount ?: 0) - 1 &&
                                    !Lab159DrawerFocusPolicy.mayExit(
                                        Lab159DrawerFocusPolicy.Border.RIGHT)
                            KeyEvent.KEYCODE_DPAD_LEFT ->
                                position == 0 && parent.rootView
                                    .findViewById<View>(R.id.nav_main)?.requestFocus() == true
                            else -> false
                        }
                    }
                }
            }
        })
        edit.setOnKeyListener { _, code, event ->
            if (event.action == KeyEvent.ACTION_DOWN &&
                code == KeyEvent.KEYCODE_DPAD_DOWN) focusPersonCircle(grid)
            else false
        }
    }

    private fun addActorSuggestionsSurface(panel: LinearLayout) {
        // HorizontalGridView è opzionale: se quel componente non è disponibile sul firmware,
        // viene usato automaticamente un elenco testuale semplice senza chiudere Cerca.
        try {
            actorSuggestionsGrid = HorizontalGridView(requireContext()).apply {
                id = View.generateViewId()
                visibility = View.GONE
                adapter = actorSuggestionsAdapter
                setItemSpacing(dp(12))
                actorEdit?.let { edit ->
                    configurePersonCircleNavigation(this, edit) {
                        platformSelector?.viewId ?: directorEdit?.id ?: View.NO_ID
                    }
                }
            }
            panel.addView(
                actorSuggestionsGrid,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(148)).apply {
                    topMargin = dp(4)
                },
            )
        } catch (error: Throwable) {
            Log.w(TAG, "Horizontal actor grid unavailable, using fallback", error)
            actorSuggestionsGrid = null
        }

        actorFallbackSuggestions = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        panel.addView(
            actorFallbackSuggestions,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )
    }

    private fun setupDirectorTextSearch() {
        val edit = directorEdit ?: return
        edit.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (suppressDirectorTextChange) return
                directorSearchJob?.cancel()
                searchViewModel?.clearDirectorSelection()
                val value = s?.toString().orEmpty().trim()
                if (value.length < 2) {
                    searchViewModel?.clearDirectorSuggestions()
                    displayDirectorSuggestions(emptyList())
                    return
                }
                directorSearchJob = viewLifecycleOwner.lifecycleScope.launch {
                    delay(300)
                    searchViewModel?.searchDirectors(value)
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })
        edit.setOnEditorActionListener { _, actionId, event ->
            val submit = actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event?.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER)
            if (submit) {
                triggerDirectorSearch()
                hideKeyboard()
                true
            } else false
        }
    }

    private fun addDirectorSuggestionsSurface(panel: LinearLayout) {
        try {
            directorSuggestionsGrid = HorizontalGridView(requireContext()).apply {
                id = View.generateViewId()
                visibility = View.GONE
                adapter = directorSuggestionsAdapter
                setItemSpacing(dp(12))
                directorEdit?.let { edit ->
                    configurePersonCircleNavigation(this, edit) {
                        countrySelector?.viewId ?: btnApplyFilters?.id ?: View.NO_ID
                    }
                }
            }
            panel.addView(
                directorSuggestionsGrid,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(148)).apply { topMargin = dp(4) },
            )
        } catch (error: Throwable) {
            Log.w(TAG, "Horizontal director grid unavailable, using fallback", error)
            directorSuggestionsGrid = null
        }
        directorFallbackSuggestions = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        panel.addView(
            directorFallbackSuggestions,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )
    }

    private fun triggerDirectorSearch() {
        val name = directorEdit?.text?.toString().orEmpty().trim()
        if (name.length < 2) {
            showSafeToast("Scrivi almeno 2 lettere del nome del regista")
            return
        }
        val vm = searchViewModel ?: run {
            showSafeToast("Motore di ricerca ancora in inizializzazione")
            return
        }
        vm.searchDirectors(name)
    }

    private fun triggerActorSearch() {
        val actorName = actorEdit?.text?.toString().orEmpty().trim()
        if (actorName.length < 2) {
            showSafeToast("Scrivi almeno 2 lettere del nome dell'attore")
            return
        }
        val vm = searchViewModel
        if (vm == null) {
            showSafeToast("Motore di ricerca ancora in inizializzazione")
            return
        }
        vm.searchActors(actorName)
    }

    private fun displayActorSuggestions(list: List<People>) {
        if (!isAdded || !this::searchHeader.isInitialized) return
        try {
            val items = list.onEach { it.itemType = AppAdapter.Type.PEOPLE_TV_ITEM }
            actorSuggestionsGrid?.let { grid ->
                actorSuggestionsAdapter.submitList(items)
                grid.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
                if (items.isNotEmpty()) {
                    actorEdit?.nextFocusDownId = grid.id
                    grid.nextFocusUpId = actorEdit?.id ?: View.NO_ID
                    grid.post { if (grid.visibility == View.VISIBLE && (grid.adapter?.itemCount ?: 0) > 0) {
                        grid.findViewHolderForAdapterPosition(0)?.itemView?.nextFocusUpId =
                            actorEdit?.id ?: View.NO_ID
                    } }
                    grid.nextFocusDownId = platformSelector?.viewId ?: View.NO_ID
                } else {
                    actorEdit?.nextFocusDownId = directorEdit?.id ?: View.NO_ID
                }
            }

            actorFallbackSuggestions?.let { fallback ->
                fallback.removeAllViews()
                if (actorSuggestionsGrid == null && items.isNotEmpty()) {
                    fallback.visibility = View.VISIBLE
                    items.take(5).forEach { person ->
                        val chip = makeActionButton(person.name, primary = false)
                        chip.setOnClickListener { selectActor(person) }
                        fallback.addView(
                            chip,
                            LinearLayout.LayoutParams(0, dp(35), 1f).apply {
                                marginEnd = dp(6)
                            },
                        )
                    }
                } else {
                    fallback.visibility = View.GONE
                }
            }
            searchHeader.post { updateGridTopPadding() }
        } catch (error: Throwable) {
            Log.e(TAG, "Displaying actor suggestions failed", error)
        }
    }

    private fun selectActor(people: People) {
        suppressActorTextChange = true
        actorEdit?.setText(people.name)
        actorEdit?.setSelection(actorEdit?.text?.length ?: 0)
        suppressActorTextChange = false
        searchViewModel?.selectActorFilter(people.id, people.name)
        savePersistedFiltersSafely()
        actorSuggestionsGrid?.visibility = View.GONE
        actorFallbackSuggestions?.visibility = View.GONE
        actorEdit?.requestFocus()
        hideKeyboard()
        searchHeader.post { updateGridTopPadding() }
    }

    private fun displayDirectorSuggestions(list: List<People>) {
        if (!isAdded || !this::searchHeader.isInitialized) return
        try {
            val items = list.onEach { it.itemType = AppAdapter.Type.PEOPLE_TV_ITEM }
            directorSuggestionsGrid?.let { grid ->
                directorSuggestionsAdapter.submitList(items)
                grid.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
                if (items.isNotEmpty()) {
                    directorEdit?.nextFocusDownId = grid.id
                    grid.nextFocusUpId = directorEdit?.id ?: View.NO_ID
                    grid.post { if (grid.visibility == View.VISIBLE && (grid.adapter?.itemCount ?: 0) > 0) {
                        grid.findViewHolderForAdapterPosition(0)?.itemView?.nextFocusUpId =
                            directorEdit?.id ?: View.NO_ID
                    } }
                    grid.nextFocusDownId = btnApplyFilters?.id ?: View.NO_ID
                } else {
                    directorEdit?.nextFocusDownId = btnApplyFilters?.id ?: View.NO_ID
                }
            }
            directorFallbackSuggestions?.let { fallback ->
                fallback.removeAllViews()
                if (directorSuggestionsGrid == null && items.isNotEmpty()) {
                    fallback.visibility = View.VISIBLE
                    items.take(5).forEach { person ->
                        val chip = makeActionButton(person.name, primary = false)
                        chip.setOnClickListener { selectDirector(person) }
                        fallback.addView(
                            chip,
                            LinearLayout.LayoutParams(0, dp(35), 1f).apply { marginEnd = dp(6) },
                        )
                    }
                } else {
                    fallback.visibility = View.GONE
                }
            }
            searchHeader.post { updateGridTopPadding() }
        } catch (error: Throwable) {
            Log.e(TAG, "Displaying director suggestions failed", error)
        }
    }

    private fun selectDirector(people: People) {
        suppressDirectorTextChange = true
        directorEdit?.setText(people.name)
        directorEdit?.setSelection(directorEdit?.text?.length ?: 0)
        suppressDirectorTextChange = false
        searchViewModel?.selectDirectorFilter(people.id, people.name)
        savePersistedFiltersSafely()
        directorSuggestionsGrid?.visibility = View.GONE
        directorFallbackSuggestions?.visibility = View.GONE
        btnApplyFilters?.requestFocus()
        hideKeyboard()
        searchHeader.post { updateGridTopPadding() }
    }

    private fun resetFilters() {
        TvCrashDiagnostics.stage("filter_reset")
        FocusTrailerPreview.stopActive()
        (activity as? MainTvActivity)?.clearRememberedPoster(this)
        searchViewModel?.tvLastDisplayed = null
        searchViewModel?.tvGlobalSelection = false
        typeSelector?.reset()
        italianSelector?.reset()
        yearSelector?.reset()
        genreSelector?.reset()
        selectedGenres.clear()
        fromSelector?.reset()
        toSelector?.reset()
        selectedSort = AdvancedSearchFilters.SortFilter.POPULARITY
        selectedCollection = AdvancedSearchFilters.CollectionFilter.ALL
        updateQuickBar()
        platformSelector?.reset()
        countrySelector?.reset()
        updateQuickBar()
        suppressActorTextChange = true
        actorEdit?.setText("")
        suppressActorTextChange = false
        suppressDirectorTextChange = true
        directorEdit?.setText("")
        suppressDirectorTextChange = false
        searchViewModel?.clearActorSelection()
        searchViewModel?.clearActorSuggestions()
        searchViewModel?.clearDirectorSelection()
        searchViewModel?.clearDirectorSuggestions()
        displayActorSuggestions(emptyList())
        displayDirectorSuggestions(emptyList())
        isGlobalSearchChecked = false
        updateGlobalSwitch()
        SearchFilterPersistence.clear(requireContext())
        // Reset means ALL, including audio; persist the visible reset selection.
        savePersistedFiltersSafely()
        if (etSearch.text?.isNotBlank() == true) submitSearch()
            else if (isGlobalSearchChecked) searchViewModel?.searchGlobal("", "it")
        else { searchViewModel?.stopAvailabilityMaintenance(); searchViewModel?.searchAdvanced("", AdvancedSearchFilters()) }
    }

    private fun showMultiGenrePicker() {
        TvCrashDiagnostics.stage("filter_multi_genre")
        FocusTrailerPreview.stopActive()
        if (!isAdded) return
        val options = AdvancedSearchFilters.GenreFilter.entries.filterNot { it == AdvancedSearchFilters.GenreFilter.ALL }
        val initial = selectedGenres.ifEmpty {
            genreSelector?.value?.takeIf { it != AdvancedSearchFilters.GenreFilter.ALL }
                ?.let { setOf(it) } ?: emptySet()
        }
        val picks = initial.toMutableSet()
        val labels = options.map { it.label }.toTypedArray()
        val checked = options.map { it in initial }.toBooleanArray()
        android.app.AlertDialog.Builder(requireContext())
            .setTitle("Generi multipli")
            .setMultiChoiceItems(labels, checked) { _, index, selected ->
                if (selected) picks.add(options[index]) else picks.remove(options[index])
            }
            .setPositiveButton("Applica") { _, _ ->
                selectedGenres.clear()
                selectedGenres.addAll(picks)
                if (selectedGenres.isNotEmpty()) genreSelector?.selectValue(AdvancedSearchFilters.GenreFilter.ALL)
                updateQuickBar()
                submitSearch()
                showSafeToast("Generi selezionati: ${selectedGenres.size}")
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun currentFilters(): AdvancedSearchFilters? {
        val from = fromSelector?.value
        val to = toSelector?.value
        if (!Lab173TvCombinedFilterPolicy.compatibleYears(yearSelector?.value, from, to)) {
            showSafeToast("Controlla anno e periodo selezionati")
            return null
        }

        val vm = searchViewModel
        val actorText = actorEdit?.text?.toString().orEmpty().trim()
        if (actorText.isNotBlank() && vm?.selectedActorId == null) {
            triggerActorSearch()
            showSafeToast("Seleziona l'attore dai suggerimenti")
            return null
        }
        val directorText = directorEdit?.text?.toString().orEmpty().trim()
        if (directorText.isNotBlank() && vm?.selectedDirectorId == null) {
            triggerDirectorSearch()
            showSafeToast("Seleziona il regista dai suggerimenti")
            return null
        }

        return AdvancedSearchFilters(
            type = typeSelector?.value ?: AdvancedSearchFilters.ContentType.ALL,
            italian = italianSelector?.value ?: AdvancedSearchFilters.ItalianFilter.YES,
            genre = genreSelector?.value ?: AdvancedSearchFilters.GenreFilter.ALL,
            genres = Lab173TvCombinedFilterPolicy.effectiveMultiGenres(
                genreSelector?.value ?: AdvancedSearchFilters.GenreFilter.ALL,
                selectedGenres,
            ),
            year = yearSelector?.value,
            dateFrom = from?.let { "%04d-01-01".format(it) },
            dateTo = to?.let { "%04d-12-31".format(it) },
            actorId = vm?.selectedActorId,
            actorName = vm?.selectedActorName.orEmpty(),
            directorId = vm?.selectedDirectorId,
            directorName = vm?.selectedDirectorName.orEmpty(),
            sort = selectedSort,
            platform = platformSelector?.value ?: AdvancedSearchFilters.PlatformFilter.ALL,
            country = countrySelector?.value ?: AdvancedSearchFilters.CountryFilter.ALL,
            collection = selectedCollection,
        )
    }

    private fun submitSearch(): Boolean {
        TvCrashDiagnostics.stage("filter_submit")
        FocusTrailerPreview.stopActive()
        val vm = searchViewModel
        if (vm == null) {
            showSafeToast("Motore di ricerca ancora in inizializzazione")
            return true
        }

        val query = etSearch.text?.toString().orEmpty().trim()
        hideKeyboard()
        if (!UserPreferences.searchFiltersEnabled) {
            (activity as? MainTvActivity)?.clearRememberedPoster(this)
            vm.tvLastDisplayed = null
            stabilizeStandardResultGrid(query, advanced = false)
            if (query.isBlank()) vm.search("") else vm.searchTitles(query)
            collapseFiltersAndFocusResults()
            return true
        }
        val requestedFilters = currentFilters() ?: return true
        // Preserve the selected country and avoid forcing a TMDb credential merely
        // to browse animated titles. Anime discovery shares the animation genre;
        // provenance is not asserted when provider metadata is incomplete.
        val filters = requestedFilters
        if (filters.type == AdvancedSearchFilters.ContentType.LIVE_TV) {
            if (filters.collection != AdvancedSearchFilters.CollectionFilter.ALL) {
                showSafeToast("Le Collezioni cinematografiche non si applicano ai canali TV")
                return true
            }
            // TV channels use their real IPTV source, never episodic TMDb titles.
            // A film-specific criterion must not be silently ignored.
            if (filters.country != AdvancedSearchFilters.CountryFilter.ALL ||
                filters.genre != AdvancedSearchFilters.GenreFilter.ALL ||
                filters.genres.isNotEmpty() || filters.year != null ||
                filters.dateFrom != null || filters.dateTo != null ||
                filters.platform != AdvancedSearchFilters.PlatformFilter.ALL ||
                !filters.actorId.isNullOrBlank() || !filters.directorId.isNullOrBlank()) {
                showSafeToast("Deseleziona i filtri di film e serie per cercare canali TV")
                return true
            }
            (activity as? MainTvActivity)?.clearRememberedPoster(this)
            vm.tvLastDisplayed = null
            savePersistedFiltersSafely()
            vm.searchLiveTv(query)
            collapseFiltersAndFocusResults()
            return true
        }
        if ((filters.country != AdvancedSearchFilters.CountryFilter.ALL ||
                filters.platform != AdvancedSearchFilters.PlatformFilter.ALL) &&
            !com.streamflixreborn.streamflix.utils.Lab164TmdbCredentialRouting.hasKey(
                UserPreferences.tmdbApiKey, com.streamflixreborn.streamflix.BuildConfig.TMDB_API_KEY)) {
            showSafeToast("Paese, piattaforma e lingua richiedono una chiave TMDb gratuita nelle Impostazioni")
            return true
        }
        (activity as? MainTvActivity)?.clearRememberedPoster(this)
        vm.tvLastDisplayed = null
        savePersistedFiltersSafely()

        if (isGlobalSearchChecked) {
            hasShownPartialIndexNotice = false
            vm.searchGlobal(query, "it", filters)
            collapseFiltersAndFocusResults()
        } else {
            stabilizeStandardResultGrid(query, advanced = filters.isActive)
            vm.searchAdvanced(query, filters)
            collapseFiltersAndFocusResults()
        }
        return true
    }

    private fun stabilizeStandardResultGrid(query: String, advanced: Boolean) {
        ensureGridColumns(if (query.isBlank() && !advanced) 5 else 6)
    }

    private fun updateGlobalSwitch() {
        ivGlobalSearchSwitch.setImageResource(
            if (isGlobalSearchChecked) R.drawable.ic_switch_on else R.drawable.ic_switch_off
        )
    }

    private fun savePersistedFiltersSafely() {
        if (!isAdded || !this::etSearch.isInitialized || !UserPreferences.searchFiltersEnabled) return
        try {
            SearchFilterPersistence.save(
                requireContext(),
                SavedSearchFilterState(
                    query = etSearch.text?.toString().orEmpty(),
                    globalSearch = isGlobalSearchChecked,
                    type = typeSelector?.value ?: AdvancedSearchFilters.ContentType.ALL,
                    italian = italianSelector?.value ?: AdvancedSearchFilters.ItalianFilter.YES,
                    year = yearSelector?.value,
                    fromYear = fromSelector?.value,
                    toYear = toSelector?.value,
                    genre = genreSelector?.value ?: AdvancedSearchFilters.GenreFilter.ALL,
                    sort = selectedSort,
                    platform = platformSelector?.value ?: AdvancedSearchFilters.PlatformFilter.ALL,
                    country = countrySelector?.value ?: AdvancedSearchFilters.CountryFilter.ALL,
                    collection = selectedCollection,
                    genres = Lab173TvCombinedFilterPolicy.effectiveMultiGenres(
                        genreSelector?.value ?: AdvancedSearchFilters.GenreFilter.ALL,
                        selectedGenres,
                    ),
                    actorId = searchViewModel?.selectedActorId,
                    actorName = actorEdit?.text?.toString().orEmpty().trim(),
                    directorId = searchViewModel?.selectedDirectorId,
                    directorName = directorEdit?.text?.toString().orEmpty().trim(),
                ),
            )
        } catch (error: Throwable) {
            Log.w(TAG, "Saving persistent filters failed", error)
        }
    }

    private fun restorePersistedFiltersSafely() {
        if (!isAdded) return
        try {
            val saved = SearchFilterPersistence.load(requireContext())
            restoreSearchText()
            // Default is OFF. A manual selection is retained only in the current TV session.
            isGlobalSearchChecked = searchViewModel?.tvGlobalSelection ?: false
            updateGlobalSwitch()
            typeSelector?.selectValue(saved.type)
            updateQuickBar()
            italianSelector?.selectValue(saved.italian)
            yearSelector?.selectValue(saved.year)
            fromSelector?.selectValue(saved.fromYear)
            toSelector?.selectValue(saved.toYear)
            genreSelector?.selectValue(saved.genre)
            selectedSort = saved.sort
            updateQuickBar()
            platformSelector?.selectValue(saved.platform)
            countrySelector?.selectValue(saved.country)
            selectedCollection = saved.collection
            selectedGenres.clear()
            selectedGenres.addAll(Lab173TvCombinedFilterPolicy.effectiveMultiGenres(saved.genre, saved.genres))
            updateQuickBar()

            suppressActorTextChange = true
            actorEdit?.setText(saved.actorName)
            suppressActorTextChange = false
            suppressDirectorTextChange = true
            directorEdit?.setText(saved.directorName)
            suppressDirectorTextChange = false

            saved.actorId?.takeIf { saved.actorName.isNotBlank() }?.let {
                searchViewModel?.selectActorFilter(it, saved.actorName)
            }
            saved.directorId?.takeIf { saved.directorName.isNotBlank() }?.let {
                searchViewModel?.selectDirectorFilter(it, saved.directorName)
            }
            // Do not start any HTTP calls merely by entering the Search screen.
            // Text and chosen IDs remain unchanged. Unselected actor/director
            // suggestions are fetched only on an explicit user interaction.
        } catch (error: Throwable) {
            Log.w(TAG, "Restoring persistent filters failed", error)
        }
    }

    private fun initializeScrollableHeader() {
        // DPAD never toggles the dropdown implicitly: only the visible arrow does.
        vgvSearch.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) false
            else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT &&
                SearchRowShortcut.isRowEnd(vgvSearch.selectedPosition, currentGridColumns, appAdapter.items.size)) {
                jumpDirectlyToSearch(vgvSearch.selectedPosition)
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                vgvSearch.selectedPosition in 0 until currentGridColumns.coerceAtLeast(1)) {
                focusSearchFromTopPosters()
            } else false
        }
    }

    private fun handleSearchPosterKey(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val currentPosition = vgvSearch.selectedPosition
        return when {
            event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT &&
                SearchRowShortcut.isRowEnd(currentPosition, currentGridColumns, appAdapter.items.size) ->
                jumpDirectlyToSearch(currentPosition)
            event.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                currentPosition in 0 until currentGridColumns -> focusSearchFromTopPosters()
            else -> false
        }
    }

    private fun updateGridTopPadding() {
        if (!isAdded || !this::searchHeader.isInitialized) return
        searchHeader.post {
            val top = searchHeader.height + dp(20)
            if (top > 0 && vgvSearch.paddingTop != top) vgvSearch.setPadding(
                vgvSearch.paddingLeft, top, vgvSearch.paddingRight, vgvSearch.paddingBottom)
        }
    }

    private fun setFilterPanelExpanded(expanded: Boolean, animate: Boolean) {
        if (!this::searchHeader.isInitialized) return
        if (expanded && !UserPreferences.searchFiltersEnabled) return
        filterPanelExpanded = expanded
        searchHeader.animate().cancel(); searchHeader.translationY = 0f
        filterPanelBody?.visibility = if (expanded) View.VISIBLE else View.GONE
        filterActionRow?.visibility = if (expanded) View.VISIBLE else View.GONE
        dropdownArrow?.apply {
            text = if (expanded) "⌃" else "⌄"
            contentDescription = if (expanded) "Chiudi i filtri" else "Apri i filtri"
        }
        searchHeader.requestLayout()
        val header = searchHeader
        header.post {
            if (!isAdded || view == null || !header.isAttachedToWindow || header !== searchHeader) return@post
            updateGridTopPadding()
            refreshRowJumpArrows()
            if (!expanded && pendingFocusFirstResult) focusFirstResultWhenReady()
        }
    }

    private fun focusRemoteSearch(): Boolean {
        if (!isAdded || !this::etSearch.isInitialized) return false
        val moved = etSearch.requestFocus()
        if (moved) {
            etSearch.isCursorVisible = true
            etSearch.selectAll()
            // Do not open the on-screen keyboard just by changing D-pad focus.
            etSearch.post { if (isAdded && etSearch.hasFocus()) hideKeyboard() }
        }
        return moved
    }

    private fun focusSearchFromTopPosters(): Boolean {
        if (Lab187RemoteFocusPolicy.action(
                Lab187RemoteFocusPolicy.Route.POSTER_TOP_UP,
                filterPanelExpanded, appAdapter.itemCount > 0
            ) != Lab187RemoteFocusPolicy.Action.FOCUS_SEARCH) return false
        if (filterPanelExpanded) setFilterPanelExpanded(false, true)
        return focusRemoteSearch()
    }

    private fun openFiltersFromResults(): Boolean {
        if (Lab187RemoteFocusPolicy.action(
                Lab187RemoteFocusPolicy.Route.SIDE_ARROW_OK,
                filterPanelExpanded, appAdapter.itemCount > 0
            ) != Lab187RemoteFocusPolicy.Action.OPEN_AND_FOCUS_SEARCH) return false
        setFilterPanelExpanded(true, true)
        return focusRemoteSearch()
    }

    private fun exitFiltersDownToPosterWall(): Boolean {
        if (Lab187RemoteFocusPolicy.action(
                Lab187RemoteFocusPolicy.Route.FOOTER_DOWN,
                filterPanelExpanded, appAdapter.itemCount > 0
            ) != Lab187RemoteFocusPolicy.Action.CLOSE_AND_FOCUS_POSTERS) return false
        // Preserve grid selection: never reset to poster 0 or restore stale row.
        setFilterPanelExpanded(false, true)
        vgvSearch.post {
            if (isAdded && !filterPanelExpanded && appAdapter.itemCount > 0) {
                vgvSearch.requestFocus()
            }
        }
        return true
    }

    private fun collapseFiltersAndFocusResults() {
        rowJumpResumePosition = 0
        rowJumpResumeIdentity = null
        rowJumpResumeLayout = null
        afterFilterReturnPending = false
        returnPosterId = null
        returnPosterPosition = RecyclerView.NO_POSITION
        returnPosterLayout = null
        setFilterPanelExpanded(false, true)
        pendingFocusFirstResult = true
    }

    private fun focusFirstResultWhenReady() {
        if (appAdapter.items.isEmpty()) return
        vgvSearch.setSelectedPosition(0)
        vgvSearch.post {
            if (vgvSearch.requestFocus()) pendingFocusFirstResult = false
        }
    }

    private fun revealSearchHeader() {
        // Dropdown state is solely user-controlled by the arrow.
    }

    private fun focusSearchContent(): Boolean {
        actorSuggestionsGrid?.let {
            if (it.visibility == View.VISIBLE && actorSuggestionsAdapter.itemCount > 0) {
                return it.requestFocus()
            }
        }
        if (appAdapter.itemCount > 0) return vgvSearch.requestFocus()
        actorEdit?.let { if (it.visibility == View.VISIBLE) return it.requestFocus() }
        btnApplyFilters?.let { return it.requestFocus() }
        return dropdownArrow?.requestFocus() ?: llGlobalSearch.requestFocus()
    }

    private fun preferredColumns(defaultColumns: Int): Int {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(requireContext())
        val size = com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy.posterHeight(
            prefs.getInt(com.streamflixreborn.streamflix.utils.TrailerPreviewPolicy.POSTER_HEIGHT, 220))
        return kotlin.math.round(defaultColumns * 220f / size).toInt().coerceIn(4,8)
    }

    private fun ensureGridColumns(requested: Int) {
        val columns = preferredColumns(requested)
        if (columns == currentGridColumns) return
        currentGridColumns = columns
        vgvSearch.setNumColumns(columns)
    }

    private fun displaySearch(list: List<AppAdapter.Item>, hasMore: Boolean) {
        val vm = searchViewModel ?: return
        ensureGridColumns(if (vm.query.isEmpty() && !vm.advancedFilters.isActive) 5 else 6)
        // A retained search belongs to the source that produced it, not to the
        // provider that happened to be opened most recently in a details screen.
        val sourceName = vm.lastSearchProviderName
        appAdapter.submitList(list.onEach { item ->
            when (item) {
                is Genre -> item.itemType = AppAdapter.Type.GENRE_GRID_TV_ITEM
                is Movie -> {
                    item.itemType = AppAdapter.Type.MOVIE_GRID_TV_ITEM
                    if (sourceName != null && item.providerName.isNullOrBlank()) item.providerName = sourceName
                }
                is TvShow -> {
                    item.itemType = AppAdapter.Type.TV_SHOW_GRID_TV_ITEM
                    if (sourceName != null && item.providerName.isNullOrBlank()) item.providerName = sourceName
                }
                is People -> item.itemType = AppAdapter.Type.PEOPLE_TV_ITEM
            }
        })
        if (hasMore && sourceName == UserPreferences.currentProvider?.name &&
            (vm.query.isNotEmpty() || vm.advancedFilters.isActive)) {
            appAdapter.setOnLoadMoreListener { vm.loadMore() }
        } else {
            appAdapter.setOnLoadMoreListener(null)
        }
        searchHeader.post {
            updateGridTopPadding()
            restorePosterIfNeeded()
            if (afterFilterReturnPending && appAdapter.items.isNotEmpty()) {
                afterFilterReturnPending = false
                // Manual poster navigation takes precedence over deferred focus.
                if (!vgvSearch.hasFocus()) restoreRowJumpPosition()
            }
            refreshRowJumpArrows()
            if (pendingFocusFirstResult) focusFirstResultWhenReady()
        }
    }

    private fun displayGlobalSearch(posters: List<AppAdapter.Item>, hasMore: Boolean) {
        // LAB152: same native TV poster grid as the single-provider search.
        // No per-provider headers, just one deduplicated wall.
        val vm = searchViewModel ?: return
        ensureGridColumns(6)
        appAdapter.submitList(posters.onEach { item ->
            when (item) {
                is Movie -> item.itemType = AppAdapter.Type.MOVIE_GRID_TV_ITEM
                is TvShow -> item.itemType = AppAdapter.Type.TV_SHOW_GRID_TV_ITEM
            }
        })
        if (hasMore) appAdapter.setOnLoadMoreListener { vm.loadMoreGlobal() }
        else appAdapter.setOnLoadMoreListener(null)
        searchHeader.post {
            updateGridTopPadding()
            restorePosterIfNeeded()
            if (afterFilterReturnPending && appAdapter.items.isNotEmpty()) {
                afterFilterReturnPending = false
                // Manual poster navigation takes precedence over deferred focus.
                if (!vgvSearch.hasFocus()) restoreRowJumpPosition()
            }
            refreshRowJumpArrows()
            if (pendingFocusFirstResult) focusFirstResultWhenReady()
        }
    }

    private fun refreshRowJumpArrows() {
        // Coalesce high-frequency scroll updates to one frame, avoiding a
        // backlog of stale arrow relayout callbacks after a DPAD movement.
        if (!isAdded || rowJumpRefreshQueued) return
        val rail = rowJumpRail ?: return
        rowJumpRefreshQueued = true
        rail.postOnAnimation {
            rowJumpRefreshQueued = false
            if (isAdded && rowJumpRail === rail) updateVisibleRowJumpArrows()
        }
    }

    private fun jumpDirectlyToSearch(position: Int): Boolean {
        if (!SearchRowShortcut.isRowEnd(position, currentGridColumns, appAdapter.items.size)) return false
        val row = SearchRowShortcut.rowOf(position, currentGridColumns)
        if (row < 0) return false
        rememberRowJump(row)
        return openFiltersFromResults()
    }

    private fun updateVisibleRowJumpArrows() {
        // Remove the old focusable arrow overlay and preserve the direct natural route.
        rowJumpRail?.let { rail -> rowJumpArrows.values.forEach { rail.removeView(it) } }
        rowJumpArrows.clear()
        if (!this::etSearch.isInitialized) return
        for (index in 0 until vgvSearch.childCount) {
            val child = vgvSearch.getChildAt(index)
            val position = vgvSearch.getChildAdapterPosition(child)
            child.nextFocusRightId = if (
                SearchRowShortcut.isRowEnd(position, currentGridColumns, appAdapter.items.size)
            ) etSearch.id else View.NO_ID
        }
    }

    private fun rememberRowJump(row: Int) {
        val preferred = SearchRowShortcut.lastIndex(row, currentGridColumns,
            appAdapter.items.size)
        if (preferred < 0) return
        rowJumpResumePosition = preferred
        rowJumpResumeIdentity = when (val item = appAdapter.items[preferred]) {
            is Movie -> "film:${item.id}"
            is TvShow -> "series:${item.id}"
            else -> null
        }
        rowJumpResumeLayout = vgvSearch.layoutManager?.onSaveInstanceState()
    }

    private fun restoreRowJumpPosition(): Boolean {
        val requested = rowJumpResumePosition
            .takeIf { it != RecyclerView.NO_POSITION }
            ?: vgvSearch.selectedPosition
        if (appAdapter.items.isEmpty() || requested < 0) return false
        val byIdentity = appAdapter.items.indexOfFirst {
            when (it) {
                is Movie -> "film:${it.id}" == rowJumpResumeIdentity
                is TvShow -> "series:${it.id}" == rowJumpResumeIdentity
                else -> false
            }
        }
        val position = SearchRowShortcut.clampToAvailable(
            if (byIdentity >= 0) byIdentity else requested, appAdapter.items.size)
        vgvSearch.setNumColumns(currentGridColumns.coerceIn(4,8))
        // Never restore a stale row while the user is already on a poster.
        if (!Lab157FocusPolicy.canRestoreSelection(
                vgvSearch.hasFocus(), position, appAdapter.items.size)) return false
        vgvSearch.setSelectedPosition(position)
        vgvSearch.post {
            if (!Lab157FocusPolicy.canCompleteDeferredFocus(
                    isAdded, vgvSearch.hasFocus(), position,
                    vgvSearch.selectedPosition)) return@post
            vgvSearch.requestFocus()
            refreshRowJumpArrows()
        }
        return true
    }

    private fun openUnifiedTypeMenu() {
        if (!isAdded) return
        val choices = listOf(
            AdvancedSearchFilters.ContentType.ALL,
            AdvancedSearchFilters.ContentType.MOVIE,
            AdvancedSearchFilters.ContentType.TV,
            AdvancedSearchFilters.ContentType.CARTOON,
            AdvancedSearchFilters.ContentType.ANIME,
            AdvancedSearchFilters.ContentType.LIVE_TV,
        )
        val labels = arrayOf("Tutti", "Film", "Serie", "Cartoni", "Anime", "TV")
        val current = choices.indexOf(typeSelector?.value).coerceAtLeast(0)
        val dialog = android.app.AlertDialog.Builder(requireContext())
            .setTitle("Tipo di contenuto")
            .setSingleChoiceItems(labels, current) { window, index ->
                typeSelector?.selectValue(choices[index])
                updateQuickBar()
                window.dismiss()
                submitSearch()
            }
            .setNegativeButton("Annulla", null)
            .create()
        dialog.show()
    }

    private fun openUnifiedSortMenu() {
        if (!isAdded) return
        val choices = Lab156UnifiedSort.options
        val labels = choices.map(Lab156UnifiedSort::label).toTypedArray()
        val dialog = android.app.AlertDialog.Builder(requireContext())
            .setTitle("Ordina risultati")
            .setSingleChoiceItems(labels, choices.indexOf(selectedSort)) { current, index ->
                (activity as? MainTvActivity)?.clearRememberedPoster(this)
                collapseFiltersAndFocusResults()
                selectedSort = choices[index]
                updateQuickBar()
                current.dismiss()
                if (searchViewModel?.reorderVisibleResults(selectedSort) != true) {
                    submitSearch()
                }
            }
            .setNegativeButton("Annulla", null)
            .create()
        dialog.show()
    }

    private fun openQuickCountryMenu() {
        if (!isAdded) return
        // Reuse the existing country selector instead of creating a second filter model.
        val choices = AdvancedSearchFilters.CountryFilter.entries.toList()
        val labels = choices.map { it.label }.toTypedArray()
        android.app.AlertDialog.Builder(requireContext())
            .setTitle("Paese di produzione")
            .setSingleChoiceItems(labels, choices.indexOf(countrySelector?.value).coerceAtLeast(0)) { dialog, index ->
                countrySelector?.selectValue(choices[index])
                updateQuickBar()
                quickCountry?.post { if (isAdded) updateQuickBar() }
                dialog.dismiss()
                submitSearch()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun openQuickAudioMenu() {
        if (!isAdded) return
        val choices = AdvancedSearchFilters.ItalianFilter.entries.toList()
        val labels = choices.map { it.label }.toTypedArray()
        android.app.AlertDialog.Builder(requireContext())
            .setTitle("Versione audio")
            .setSingleChoiceItems(labels, choices.indexOf(italianSelector?.value).coerceAtLeast(0)) { dialog, index ->
                italianSelector?.selectValue(choices[index])
                updateQuickBar()
                quickAudio?.post { if (isAdded) updateQuickBar() }
                dialog.dismiss()
                submitSearch()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun openQuickPlatformMenu() {
        if (!isAdded) return
        val choices = AdvancedSearchFilters.PlatformFilter.entries.toList()
        android.app.AlertDialog.Builder(requireContext())
            .setTitle("Piattaforma")
            .setSingleChoiceItems(choices.map { it.label }.toTypedArray(),
                choices.indexOf(platformSelector?.value).coerceAtLeast(0)) { dialog, index ->
                platformSelector?.selectValue(choices[index])
                dialog.dismiss()
                quickPlatform?.post { updateQuickBar() }
                submitSearch()
            }.setNegativeButton("Annulla", null).show()
    }

    private fun openQuickYearMenu() {
        if (!isAdded) return
        YearDecadePicker.show(requireContext(), "Anno singolo", yearSelector?.value) { year ->
            yearSelector?.selectValue(year)
            if (year != null) { fromSelector?.reset(); toSelector?.reset() }
            updateQuickBar()
            submitSearch()
        }
    }

    private fun openCollectionMenu() {
        if (!isAdded) return
        val choices = AdvancedSearchFilters.CollectionFilter.entries.toList()
        android.app.AlertDialog.Builder(requireContext())
            .setTitle("Collezioni")
            .setSingleChoiceItems(choices.map { it.label }.toTypedArray(),
                choices.indexOf(selectedCollection).coerceAtLeast(0)) { dialog, index ->
                selectedCollection = choices[index]
                dialog.dismiss()
                updateQuickBar()
                submitSearch()
            }.setNegativeButton("Annulla", null).show()
    }

    private fun updateQuickBar() {
        val selectedType = typeSelector?.value
        quickAll?.contentDescription = "Tipo: " + (when (selectedType) {
            AdvancedSearchFilters.ContentType.MOVIE -> "Film"
            AdvancedSearchFilters.ContentType.TV -> "Serie"
            AdvancedSearchFilters.ContentType.CARTOON -> "Cartoni"
            AdvancedSearchFilters.ContentType.ANIME -> "Anime"
            AdvancedSearchFilters.ContentType.LIVE_TV -> "TV"
            else -> "Tutti"
        })
        val chosenCountry = countrySelector?.value ?: AdvancedSearchFilters.CountryFilter.ALL
        quickCountry?.contentDescription = "Paese: " + chosenCountry.label
        val chosenGenres = Lab173TvCombinedFilterPolicy.effectiveMultiGenres(genreSelector?.value ?: AdvancedSearchFilters.GenreFilter.ALL, selectedGenres).ifEmpty {
            genreSelector?.value?.takeIf { it != AdvancedSearchFilters.GenreFilter.ALL }
                ?.let { setOf(it) } ?: emptySet()
        }
        quickGenre?.contentDescription = "Generi: " +
            (if (chosenGenres.isEmpty()) "Tutti" else chosenGenres.joinToString { it.label })
        quickAudio?.contentDescription = "Lingua: " + (italianSelector?.value ?: AdvancedSearchFilters.ItalianFilter.YES).label
        quickDate?.contentDescription = "Ordina: " + Lab156UnifiedSort.label(selectedSort)
        quickCollection?.contentDescription = "Collezioni: " + selectedCollection.label
        quickPlatform?.contentDescription = "Piattaforma: " +
            (platformSelector?.value?.label ?: "Tutte")
        quickYear?.contentDescription = "Anno: " +
            (yearSelector?.value?.toString() ?: "Tutti")
        // All selectors are shared with existing search. No duplicated filter UI.
    }

    private fun rememberPoster(id: String, kind: String) {
        returnPosterId = "$kind:$id"
        returnPosterPosition = vgvSearch.selectedPosition
        // Store only the movie identity and position, never a 1-column stale layout.
        returnPosterLayout = null
    }

    private fun restorePosterIfNeeded() {
        val anchor = returnPosterId ?: return
        // A delayed details result must never steal the user's active focus.
        if (vgvSearch.hasFocus()) {
            returnPosterId = null
            returnPosterPosition = RecyclerView.NO_POSITION
            returnPosterLayout = null
            return
        }
        if (appAdapter.items.isEmpty()) return
        val index = appAdapter.items.indexOfFirst {
            when (it) {
                is Movie -> "film:${it.id}" == anchor
                is TvShow -> "series:${it.id}" == anchor
                else -> false
            }
        }.takeIf { it >= 0 } ?: returnPosterPosition
        if (index !in appAdapter.items.indices) return
        vgvSearch.setNumColumns(currentGridColumns.coerceIn(4,8))
        vgvSearch.setSelectedPosition(index)
        vgvSearch.post {
            if (!isAdded) return@post
            if (Lab157FocusPolicy.canCompleteDeferredFocus(
                    isAdded, vgvSearch.hasFocus(), index,
                    vgvSearch.selectedPosition)) {
                vgvSearch.requestFocus()
            }
            returnPosterId = null
            returnPosterPosition = RecyclerView.NO_POSITION
            returnPosterLayout = null
            pendingFocusFirstResult = false
        }
    }

    private fun startVoiceSearch() {
        try {
            val helper = voiceHelper ?: VoiceRecognitionHelper(
                fragment = this,
                onResult = { query ->
                    if (!isAdded) return@VoiceRecognitionHelper
                    btnSearchVoice.clearAnimation()
                    etSearch.setText(query)
                    submitSearch()
                },
                onError = { message ->
                    if (isAdded) {
                        btnSearchVoice.clearAnimation()
                        showSafeToast(message)
                    }
                },
                onListeningStateChanged = {
                    if (isAdded) {
                        val blink = AlphaAnimation(1f, 0.3f).apply {
                            duration = 500
                            repeatCount = Animation.INFINITE
                            repeatMode = Animation.REVERSE
                        }
                        btnSearchVoice.startAnimation(blink)
                        etSearch.hint = getString(R.string.voice_prompt)
                    }
                },
            ).also { voiceHelper = it }

            if (!helper.isAvailable()) {
                btnSearchVoice.visibility = View.GONE
                return
            }
            if (!helper.isListening) helper.startWithPermissionCheck()
        } catch (error: Throwable) {
            Log.e(TAG, "Voice search unavailable", error)
            btnSearchVoice.clearAnimation()
            btnSearchVoice.visibility = View.GONE
            showSafeToast("Ricerca vocale non disponibile su questo dispositivo")
        }
    }

    private fun switchProviderIfNeeded(providerName: String?, endpoint: String?) {
        val previousName = UserPreferences.currentProvider?.name
        val target = ProviderSelection.select(providerName, endpoint) ?: return
        if (previousName != target.name || !endpoint.isNullOrBlank()) {
            showSafeToast(getString(R.string.switching_to_provider, target.name))
        }
    }

    private fun <T> makeSelector(
        title: String,
        values: List<T>,
        labeler: (T) -> String,
    ): DropdownSelector<T> {
        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(makeLabel(title, 12f, false, Color.rgb(169, 178, 194)))

        // Stessa struttura grafica del Mobile: cornice, Spinner trasparente e
        // chevron a destra. Viene costruita qui, dopo il primo frame, così non
        // torna nel layout statico che aveva reso fragile l'apertura di Cerca TV.
        val controlFrame = FrameLayout(requireContext()).apply {
            id = View.generateViewId()
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            contentDescription = title
            setBackgroundResource(R.drawable.bg_filter_control_tv)
        }

        val labels = values.map(labeler)
        val spinner = Spinner(requireContext(), Spinner.MODE_DROPDOWN).apply {
            isFocusable = false
            isClickable = false
            background = null
            setPadding(dp(12), 0, dp(30), 0)
            adapter = ArrayAdapter(
                requireContext(),
                R.layout.item_filter_spinner_tv,
                labels,
            ).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setPopupBackgroundDrawable(ColorDrawable(Color.rgb(48, 48, 48)))
            dropDownVerticalOffset = dp(2)
            post {
                if (width > 0) dropDownWidth = width
            }
        }
        controlFrame.addView(
            spinner,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val chevron = ImageView(requireContext()).apply {
            setImageResource(R.drawable.ic_filter_chevron_down)
            isFocusable = false
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        controlFrame.addView(
            chevron,
            FrameLayout.LayoutParams(dp(18), dp(18)).apply {
                gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
                marginEnd = dp(9)
            },
        )

        root.addView(
            controlFrame,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(35)),
        )
        return DropdownSelector(title, root, controlFrame, spinner, values)
    }

    private fun addSelectorToRow(row: LinearLayout, selector: DropdownSelector<*>?) {
        val control = selector ?: return
        row.addView(
            control.root,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            },
        )
    }

    private fun makeLabel(
        text: String,
        size: Float,
        bold: Boolean,
        color: Int = Color.WHITE,
    ) = TextView(requireContext()).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, if (size < 14f) dp(1) else 0, 0, dp(1))
    }

    private fun makeActionButton(text: String, primary: Boolean): TextView =
        TextView(requireContext()).apply {
            id = View.generateViewId()
            this.text = text
            isFocusable = true
            isClickable = true
            gravity = android.view.Gravity.CENTER
            setTextColor(
                androidx.core.content.ContextCompat.getColorStateList(
                    requireContext(), R.color.tv_filter_focus_text_lab187
                )
            )
            textSize = 15f
            setBackgroundResource(
                if (primary) R.drawable.bg_filter_action_primary_tv
                else R.drawable.bg_filter_action_secondary_tv
            )
        }

    private fun showSafeToast(message: String) {
        if (!isAdded || message.isBlank()) return
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private inner class DropdownSelector<T>(
        private val title: String,
        val root: LinearLayout,
        private val focusView: FrameLayout,
        private val spinner: Spinner,
        private val values: List<T>,
    ) {
        val value: T
            get() {
                val selected = spinner.selectedItemPosition.takeIf { it in values.indices } ?: 0
                return values[selected]
            }
        val viewId: Int get() = focusView.id
        private var onLongPressAction: (() -> Unit)? = null

        fun setLongPressAction(action: () -> Unit) {
            onLongPressAction = action
            focusView.setOnLongClickListener { action(); true }
        }

        init {
            require(values.isNotEmpty())

            focusView.setOnClickListener { openDropdown() }
            focusView.setOnFocusChangeListener { _, hasFocus ->
                // The Spinner view itself isn't focusable. Update the visible
                // selected label when its enclosing control receives focus.
                (spinner.selectedView as? TextView)?.setTextColor(
                    if (hasFocus) Color.rgb(22, 43, 64) else Color.WHITE
                )
                if (hasFocus && !filterPanelExpanded) revealSearchHeader()
            }
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?,
                                            position: Int, id: Long) {
                    if (title == "Genere" && position > 0 && spinner.selectedItemPosition == position) selectedGenres.clear()
                    // Spinner recreates its selected label when the chosen filter
                    // changes, so reapply the same focused text contrast.
                    (view as? TextView)?.setTextColor(
                        if (focusView.hasFocus()) Color.rgb(22, 43, 64) else Color.WHITE
                    )
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
            focusView.setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                if (event.isLongPress && onLongPressAction != null) {
                    onLongPressAction?.invoke()
                    return@setOnKeyListener true
                }
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT ->
                        // A self-target marks the last item of a row: never
                        // escape the drawer to the right.
                        focusView.nextFocusRightId == focusView.id &&
                            !Lab159DrawerFocusPolicy.mayExit(Lab159DrawerFocusPolicy.Border.RIGHT)
                    KeyEvent.KEYCODE_DPAD_UP ->
                        focusView.nextFocusUpId == focusView.id &&
                            !Lab159DrawerFocusPolicy.mayExit(Lab159DrawerFocusPolicy.Border.TOP)
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        openDropdown()
                        true
                    }
                    // Sinistra/destra/su/giù NON cambiano il valore: restano
                    // disponibili alla normale navigazione D-pad tra le caselle.
                    else -> false
                }
            }
        }

        fun reset() {
            spinner.setSelection(0, false)
        }

        fun selectValue(value: T?) {
            val index = values.indexOfFirst { it == value }
            spinner.setSelection(if (index >= 0) index else 0, false)
        }

        fun requestFocus(): Boolean = focusView.requestFocus()

        fun setNextFocus(
            left: Int? = null,
            right: Int? = null,
            up: Int? = null,
            down: Int? = null,
        ) {
            left?.let { focusView.nextFocusLeftId = it }
            right?.let { focusView.nextFocusRightId = it }
            up?.let { focusView.nextFocusUpId = it }
            down?.let { focusView.nextFocusDownId = it }
        }

        private fun openDropdown() {
            TvCrashDiagnostics.stage("filter_dropdown")
            FocusTrailerPreview.stopActive()
            if (!isAdded) return
            try {
                if (title in listOf("Anno", "Dal", "Al") && values.all { it == null || it is Int }) {
                    YearDecadePicker.show(requireContext(), title, value as? Int) { chosen ->
                        spinner.setSelection(values.indexOfFirst { it == chosen }.coerceAtLeast(0), false)
                    }
                } else spinner.performClick()
            } catch (error: Throwable) {
                Log.e(TAG, "Filter dropdown '$title' failed", error)
                showSafeToast("Impossibile aprire il filtro $title")
            }
        }
    }

    companion object {
        private const val TAG = "SearchTvSafe"
    }
}


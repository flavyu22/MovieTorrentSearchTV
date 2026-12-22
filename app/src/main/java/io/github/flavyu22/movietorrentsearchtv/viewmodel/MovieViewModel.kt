package io.github.flavyu22.movietorrentsearchtv.viewmodel

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import android.util.LruCache
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.flavyu22.movietorrentsearchtv.api.RetrofitClient
import io.github.flavyu22.movietorrentsearchtv.data.library.LibraryBackupCodec
import io.github.flavyu22.movietorrentsearchtv.data.library.LibraryBackupFiles
import io.github.flavyu22.movietorrentsearchtv.data.library.LibraryRepository
import io.github.flavyu22.movietorrentsearchtv.data.library.PlaybackProgress
import io.github.flavyu22.movietorrentsearchtv.data.metadata.TitleInfoRepository
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TitleInfo
import io.github.flavyu22.movietorrentsearchtv.repository.CatalogueIssue
import io.github.flavyu22.movietorrentsearchtv.repository.CatalogueQuery
import io.github.flavyu22.movietorrentsearchtv.repository.CatalogueRepository
import io.github.flavyu22.movietorrentsearchtv.repository.TmdbNotConfiguredException
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverEndpoint
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverRepository
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueSanitizer
import io.github.flavyu22.movietorrentsearchtv.util.TmdbLocale
import io.github.flavyu22.movietorrentsearchtv.api.AppGson
import com.google.gson.reflect.TypeToken
import io.github.flavyu22.movietorrentsearchtv.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

class MovieViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    data class MovieUiState(
        val movies: List<Movie> = emptyList(),
        val isLoading: Boolean = false,
        val isEmptyResult: Boolean = false,
        val currentPage: Int = 1,
        val isSeriesMode: Boolean = false,
        val isHistoryMode: Boolean = false,
        val isFavoritesMode: Boolean = false,
        val selectedGenre: String = "All",
        val selectedYear: String = "All",
        val selectedQuality: String = "All",
        val selectedRating: String = "All",
        val searchQuery: String = "",
        val lastClickedMovieId: Long? = null,
        val error: Boolean = false,
        val errorMessage: String? = null,
        val catalogueIssue: CatalogueIssue? = null,
    ) {
        internal fun toCatalogueQuery() = CatalogueQuery(
            searchQuery = searchQuery,
            selectedGenre = selectedGenre,
            selectedYear = selectedYear,
            selectedQuality = selectedQuality,
            selectedRating = selectedRating,
            currentPage = currentPage,
            isSeriesMode = isSeriesMode,
        )
    }

    private val gson = AppGson.instance
    private val settingsPrefs = application.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
    private val appPrefs = application.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
    private val library = LibraryRepository.get(application)
    private val titleInfos = TitleInfoRepository.get(application)
    private val selectionPrefs = application.getSharedPreferences(SELECTION_PREFS, Context.MODE_PRIVATE)
    private val searchHistoryPrefs = application.getSharedPreferences(SEARCH_HISTORY_PREFS, Context.MODE_PRIVATE)
    private val apiService by lazy { RetrofitClient.getInstance(application) }
    private val catalogue = CatalogueRepository(
        api = { apiService },
        apiKey = { tmdbApiKey },
        language = { TmdbLocale.fromAppLanguage(appPrefs.getString(APP_LANGUAGE, "EN")) },
    )
    private val apiCache = LruCache<String, List<Movie>>(API_CACHE_ENTRIES)
    private val searchGeneration = AtomicLong(0L)
    private val selectionGeneration = AtomicLong(0L)
    private val searchHistoryGeneration = AtomicLong(0L)
    private val selectionWriteMutex = Mutex()
    private val searchHistoryWriteMutex = Mutex()

    // A blank stored value means "no user key": fall back to the built-in one instead of
    // letting an emptied settings field disable TMDB.
    private val tmdbApiKey get() = appPrefs.getString("tmdb_api_key", null)
        ?.takeIf(String::isNotBlank)
        ?: BuildConfig.TMDB_API_KEY

    private val torrserverRepository = TorrserverRepository(application)
    private var searchJob: Job? = null

    private val _uiState = MutableStateFlow(
        MovieUiState(
            searchQuery = savedStateHandle[KEY_SEARCH_QUERY] ?: "",
            currentPage = savedStateHandle[KEY_CURRENT_PAGE] ?: 1,
            selectedGenre = savedStateHandle[KEY_SELECTED_GENRE] ?: "All",
            selectedYear = savedStateHandle[KEY_SELECTED_YEAR] ?: "All",
            selectedQuality = savedStateHandle[KEY_SELECTED_QUALITY] ?: "All",
            selectedRating = savedStateHandle[KEY_SELECTED_RATING] ?: "All",
            isSeriesMode = savedStateHandle[KEY_SERIES_MODE] ?: false,
            isHistoryMode = savedStateHandle[KEY_HISTORY_MODE] ?: false,
            isFavoritesMode = savedStateHandle[KEY_FAVORITES_MODE] ?: false,
        )
    )
    val uiState: StateFlow<MovieUiState> = _uiState.asStateFlow()

    val movies get() = _uiState.value.movies
    val isLoading get() = _uiState.value.isLoading
    val currentPage get() = _uiState.value.currentPage
    val isHistoryMode get() = _uiState.value.isHistoryMode
    val isFavoritesMode get() = _uiState.value.isFavoritesMode
    val isSeriesMode get() = _uiState.value.isSeriesMode
    val selectedGenre get() = _uiState.value.selectedGenre
    val selectedYear get() = _uiState.value.selectedYear
    val selectedQuality get() = _uiState.value.selectedQuality
    val selectedRating get() = _uiState.value.selectedRating
    val searchQuery get() = _uiState.value.searchQuery
    val lastClickedMovieId get() = _uiState.value.lastClickedMovieId

    private val _pendingUrl = MutableStateFlow(savedStateHandle.get<String>(KEY_PENDING_URL))
    fun setPendingUrl(url: String) {
        if (url.length !in 1..MAX_PENDING_URL_CHARS || url.any(Char::isISOControl)) return
        _pendingUrl.value = url
        savedStateHandle[KEY_PENDING_URL] = url
    }

    fun consumePendingUrl(): String? = _pendingUrl.value.also {
        _pendingUrl.value = null
        savedStateHandle.remove<String>(KEY_PENDING_URL)
    }

    private val _torrserverAddress = MutableStateFlow(
        TorrserverEndpoint.normalize(
            settingsPrefs.getString(TORRSERVER_ADDRESS, "").orEmpty(),
        ).orEmpty()
    )
    val torrserverAddress = _torrserverAddress.asStateFlow()

    // Null until the database has been read.
    private val _movieHistory = MutableStateFlow<List<Movie>?>(null)
    private val _favoriteMovies = MutableStateFlow<List<Movie>?>(null)
    val favoriteMovieIds: StateFlow<Set<Long>> = _favoriteMovies
        .map { movies -> movies.orEmpty().mapTo(linkedSetOf(), Movie::id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    private val _selectedMovie = MutableStateFlow(loadSelectedMovieFromPrefs())
    private val _searchHistory = MutableStateFlow(loadSearchHistoryFromPrefs())
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()

    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == TORRSERVER_ADDRESS) {
            _torrserverAddress.value = TorrserverEndpoint.normalize(
                settingsPrefs.getString(TORRSERVER_ADDRESS, "").orEmpty(),
            ).orEmpty()
        }
    }

    init {
        settingsPrefs.registerOnSharedPreferenceChangeListener(settingsListener)
        // Older versions stored an entire remote Movie graph in the saved-state Bundle.
        // Drop that migration key to avoid TransactionTooLarge during process state save.
        savedStateHandle.remove<String>(KEY_SELECTED_MOVIE)
        viewModelScope.launch {
            library.history.collect { movies ->
                _movieHistory.value = movies
                if (isHistoryMode) showLocalMovies(movies)
            }
        }
        viewModelScope.launch {
            library.myList.collect { movies ->
                _favoriteMovies.value = movies
                if (isFavoritesMode) showLocalMovies(movies)
            }
        }
        tryAutoDiscoverTorrserver()
    }

    private fun tryAutoDiscoverTorrserver() {
        if (_torrserverAddress.value.isNotBlank()) return
        val selectionGeneration = settingsPrefs.getLong(TORRSERVER_SELECTION_REVISION, 0L)
        // An explicitly cleared address remains disabled across cold starts.
        if (selectionGeneration > 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            val loopback = "http://127.0.0.1:8090"
            val localStatus = torrserverRepository.checkServerStatus(loopback)
            if (localStatus != null) {
                withContext(Dispatchers.Main.immediate) {
                    if (selectionGeneration == settingsPrefs.getLong(TORRSERVER_SELECTION_REVISION, 0L) &&
                        settingsPrefs.getString(TORRSERVER_ADDRESS, "").isNullOrBlank()
                    ) saveTorrserverAddress(loopback)
                }
                return@launch
            }

            if (BuildConfig.ALLOW_LAN_CLEARTEXT) {
                val discovered = torrserverRepository.scanNetwork()
                val firstValid = discovered.firstOrNull { it.isOnline }
                if (firstValid != null) {
                    val address = firstValid.address ?: "http://${firstValid.ip}:${firstValid.port}"
                    withContext(Dispatchers.Main.immediate) {
                        if (selectionGeneration == settingsPrefs.getLong(TORRSERVER_SELECTION_REVISION, 0L) &&
                            settingsPrefs.getString(TORRSERVER_ADDRESS, "").isNullOrBlank()
                        ) saveTorrserverAddress(address)
                    }
                }
            }
        }
    }

    fun updateSearchQuery(query: String) = updateState {
        copy(searchQuery = query.take(MAX_SEARCH_QUERY_CHARS))
    }

    fun searchMovies(
        query: String,
        genre: String? = null,
        year: String? = null,
        quality: String? = null,
        rating: String? = null,
        page: Int = 1,
        isSeries: Boolean = _uiState.value.isSeriesMode
    ) {
        updateState {
            copy(
                searchQuery = query.take(MAX_SEARCH_QUERY_CHARS),
                selectedGenre = genre?.take(MAX_FILTER_CHARS) ?: "All",
                selectedYear = year?.take(MAX_FILTER_CHARS) ?: "All",
                selectedQuality = quality?.take(MAX_FILTER_CHARS) ?: "All",
                selectedRating = rating?.take(MAX_FILTER_CHARS) ?: "All",
                isSeriesMode = isSeries,
                isHistoryMode = false,
                isFavoritesMode = false,
                currentPage = normalizePage(page)
            )
        }
        if (query.isNotBlank()) recordSearchQuery(query)
        executeSearch()
    }

    fun loadPopularMovies(page: Int = 1, isSeries: Boolean = _uiState.value.isSeriesMode) {
        updateState {
            copy(
                searchQuery = "",
                isSeriesMode = isSeries,
                isHistoryMode = false,
                isFavoritesMode = false,
                currentPage = normalizePage(page),
                selectedGenre = "All",
                selectedYear = "All",
                selectedQuality = "All",
                selectedRating = "All"
            )
        }
        executeSearch()
    }

    fun goToNextPage() {
        if (_uiState.value.currentPage >= MAX_CATALOGUE_PAGE) return
        updateState { copy(currentPage = normalizePage(currentPage + 1)) }
        executeSearch()
    }

    fun goToPreviousPage() {
        if (_uiState.value.currentPage <= 1) return
        updateState { copy(currentPage = currentPage - 1) }
        executeSearch()
    }

    fun retrySearch() = executeSearch(forceRefresh = true)

    private fun executeSearch(forceRefresh: Boolean = false) {
        val state = _uiState.value
        val generation = searchGeneration.incrementAndGet()
        searchJob?.cancel()

        if (state.isHistoryMode || state.isFavoritesMode) {
            showLocalMovies(if (state.isFavoritesMode) _favoriteMovies.value else _movieHistory.value)
            return
        }

        val query = state.toCatalogueQuery()
        val cacheKey = catalogue.cacheKey(query)
        if (!forceRefresh) {
            apiCache.get(cacheKey)?.let { cached ->
                updateIfCurrent(generation) {
                    copy(
                        movies = cached,
                        isLoading = false,
                        isEmptyResult = cached.isEmpty(),
                        error = false,
                        errorMessage = null,
                        catalogueIssue = null,
                    )
                }
                return
            }
        } else {
            apiCache.remove(cacheKey)
        }

        updateIfCurrent(generation) {
            copy(
                isLoading = true,
                isEmptyResult = false,
                error = false,
                errorMessage = null,
                catalogueIssue = null,
            )
        }
        searchJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val page = if (state.isSeriesMode) {
                    catalogue.fetchSeries(query)
                } else {
                    catalogue.fetchMovies(query) { early ->
                        updateIfCurrent(generation) { copy(movies = early, isLoading = false) }
                    }
                }
                ensureCurrent(generation)
                if (page.issue == null) apiCache.put(cacheKey, page.movies)
                updateIfCurrent(generation) {
                    copy(
                        movies = page.movies,
                        isLoading = false,
                        isEmptyResult = page.movies.isEmpty(),
                        error = false,
                        errorMessage = null,
                        catalogueIssue = page.issue,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (missingConfiguration: TmdbNotConfiguredException) {
                updateIfCurrent(generation) {
                    copy(
                        isLoading = false,
                        isEmptyResult = false,
                        error = true,
                        errorMessage = null,
                        catalogueIssue = CatalogueIssue.TMDB_NOT_CONFIGURED,
                    )
                }
            } catch (failure: Exception) {
                Log.e(TAG, "Movie search failed", failure)
                updateIfCurrent(generation) {
                    copy(
                        isLoading = false,
                        isEmptyResult = false,
                        error = true,
                        errorMessage = null,
                        catalogueIssue = CatalogueIssue.NETWORK,
                    )
                }
            }
        }
    }

    fun loadHistoryMovies() {
        searchGeneration.incrementAndGet()
        searchJob?.cancel()
        updateState { copy(isHistoryMode = true, isFavoritesMode = false) }
        showLocalMovies(_movieHistory.value)
    }

    fun loadFavoritesMovies() {
        searchGeneration.incrementAndGet()
        searchJob?.cancel()
        updateState { copy(isHistoryMode = false, isFavoritesMode = true) }
        showLocalMovies(_favoriteMovies.value)
    }

    /** Shows My List or the history; null while the database is still being read. */
    private fun showLocalMovies(movies: List<Movie>?) = updateState {
        copy(
            movies = movies.orEmpty(),
            isLoading = movies == null,
            isEmptyResult = movies?.isEmpty() == true,
            error = false,
            errorMessage = null,
            catalogueIssue = null,
        )
    }

    fun toggleFavorite(movie: Movie) {
        library.toggleMyList(CatalogueSanitizer.movie(movie)?.copy(torrents = null) ?: return)
    }

    fun clearFavorites() = library.clearMyList()

    fun addToHistory(movie: Movie) {
        library.addToHistory(CatalogueSanitizer.movie(movie)?.copy(torrents = null) ?: return)
    }

    fun clearHistory() = library.clearHistory()

    /** A title of the history or of My List, waiting for the database if needed. */
    suspend fun libraryMovie(contentId: Long): Movie? =
        library.history.first().firstOrNull { it.id == contentId }
            ?: library.myList.first().firstOrNull { it.id == contentId }

    suspend fun titleInfo(movie: Movie): TitleInfo? = titleInfos.info(movie)

    suspend fun episodeNames(movie: Movie, season: Int): Map<Int, String> =
        titleInfos.episodeNames(movie, season)

    private var resumeOnOpen: Long? = null

    /** The details page of [contentId] continues the playback by itself, once. */
    fun requestResume(contentId: Long?) {
        resumeOnOpen = contentId
    }

    fun consumeResume(contentId: Long): Boolean =
        (resumeOnOpen == contentId).also { if (it) resumeOnOpen = null }

    fun playbackProgress(contentId: Long): Flow<List<PlaybackProgress>> = library.progress(contentId)

    fun recordPlaybackStart(started: PlaybackProgress, startMs: Long) =
        library.recordStart(started, startMs)

    sealed interface BackupResult {
        data object Saved : BackupResult
        data class SavedInApp(val path: String) : BackupResult
        data object Restored : BackupResult
        data class NotFound(val folder: String) : BackupResult
        data object Invalid : BackupResult
        data object Failed : BackupResult
    }

    private val backupFiles = LibraryBackupFiles(application)
    private val _backupResult = MutableStateFlow<BackupResult?>(null)
    val backupResult: StateFlow<BackupResult?> = _backupResult.asStateFlow()

    fun clearBackupResult() {
        _backupResult.value = null
    }

    fun suggestedBackupName(): String = backupFiles.suggestedName()

    /** Saves to [uri], or to the app's own folder when the device has no file picker. */
    fun exportBackup(uri: Uri?) = runBackup {
        val content = LibraryBackupCodec.encode(
            library.snapshot(_searchHistory.value),
            System.currentTimeMillis(),
        )
        if (uri != null) {
            backupFiles.write(uri, content)
            BackupResult.Saved
        } else {
            BackupResult.SavedInApp(backupFiles.writeToFolder(content).path)
        }
    }

    fun importBackup(uri: Uri?) = runBackup {
        val content = if (uri != null) backupFiles.read(uri) else backupFiles.readFromFolder()
        if (content == null) {
            BackupResult.NotFound(backupFiles.folder?.path.orEmpty())
        } else {
            val snapshot = LibraryBackupCodec.decode(content, System.currentTimeMillis())
            if (snapshot == null) {
                BackupResult.Invalid
            } else {
                library.restore(snapshot)
                withContext(Dispatchers.Main) {
                    val searches = cleanSearches(_searchHistory.value + snapshot.searches)
                    _searchHistory.value = searches
                    persistSearchHistory(searches)
                }
                BackupResult.Restored
            }
        }
    }

    private fun runBackup(block: suspend () -> BackupResult) {
        _backupResult.value = null
        viewModelScope.launch(Dispatchers.IO) {
            _backupResult.value = try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e(TAG, "The backup failed", failure)
                BackupResult.Failed
            }
        }
    }

    fun clearSearchHistory() {
        if (_searchHistory.value.isEmpty()) return
        _searchHistory.value = emptyList()
        val generation = searchHistoryGeneration.incrementAndGet()
        viewModelScope.launch(Dispatchers.IO) {
            searchHistoryWriteMutex.withLock {
                if (generation == searchHistoryGeneration.get()) {
                    searchHistoryPrefs.edit(commit = true) {
                        remove(SEARCH_HISTORY_JSON)
                    }
                }
            }
        }
    }

    private fun recordSearchQuery(rawQuery: String) {
        val query = rawQuery.trim().replace(WHITESPACE_PATTERN, " ").take(MAX_SEARCH_QUERY_CHARS)
        if (query.length < 2) return
        val current = _searchHistory.value
        val updated = buildList(MAX_SEARCH_HISTORY_ITEMS) {
            add(query)
            current.asSequence()
                .filter { !it.equals(query, ignoreCase = true) }
                .take(MAX_SEARCH_HISTORY_ITEMS - 1)
                .forEach(::add)
        }
        if (updated == current) return
        _searchHistory.value = updated
        persistSearchHistory(updated)
    }

    private fun persistSearchHistory(queries: List<String>) {
        val generation = searchHistoryGeneration.incrementAndGet()
        viewModelScope.launch(Dispatchers.IO) {
            // A newer write already superseded this one: skip the JSON serialization
            // entirely instead of building a string the generation check would discard.
            if (generation != searchHistoryGeneration.get()) return@launch
            val json = gson.toJson(queries)
            if (json.length > MAX_SEARCH_HISTORY_JSON_CHARS) return@launch
            searchHistoryWriteMutex.withLock {
                if (generation == searchHistoryGeneration.get()) {
                    searchHistoryPrefs.edit(commit = true) {
                        putString(SEARCH_HISTORY_JSON, json)
                    }
                }
            }
        }
    }

    private fun loadSearchHistoryFromPrefs(): List<String> {
        val json = searchHistoryPrefs.getString(SEARCH_HISTORY_JSON, null)
            ?.takeIf { it.isNotBlank() && it.length <= MAX_SEARCH_HISTORY_JSON_CHARS }
            ?: return emptyList()
        return cleanSearches(
            runCatching {
                val type = object : TypeToken<List<String?>>() {}.type
                gson.fromJson<List<String?>>(json, type).orEmpty()
            }.getOrDefault(emptyList()),
        )
    }

    private fun cleanSearches(searches: List<String?>): List<String> =
        searches.asSequence()
            .filterNotNull()
            .map { it.trim().replace(WHITESPACE_PATTERN, " ").take(MAX_SEARCH_QUERY_CHARS) }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(MAX_SEARCH_HISTORY_ITEMS)
            .toList()

    fun selectMovie(movie: Movie) {
        val selected = CatalogueSanitizer.movie(movie) ?: return
        _selectedMovie.value = selected
        persistSelectedMovie(selected.copy(torrents = null))
    }

    fun findMovie(movieId: Long): Movie? = _selectedMovie.value?.takeIf { it.id == movieId }
        ?: _uiState.value.movies.firstOrNull { it.id == movieId }
        ?: _movieHistory.value?.firstOrNull { it.id == movieId }
        ?: _favoriteMovies.value?.firstOrNull { it.id == movieId }

    fun onMovieClicked(id: Long) {
        updateState { copy(lastClickedMovieId = id) }
    }

    fun consumeLastClickedMovieId(id: Long) {
        updateState {
            if (lastClickedMovieId == id) copy(lastClickedMovieId = null) else this
        }
    }

    fun saveTorrserverAddress(address: String) {
        if (address.isBlank()) {
            _torrserverAddress.value = ""
            settingsPrefs.edit {
                remove(TORRSERVER_ADDRESS)
                putLong(
                    TORRSERVER_SELECTION_REVISION,
                    settingsPrefs.getLong(TORRSERVER_SELECTION_REVISION, 0L) + 1L,
                )
            }
            return
        }
        val normalized = TorrserverEndpoint.normalize(address) ?: return
        _torrserverAddress.value = normalized
        settingsPrefs.edit {
            putString(TORRSERVER_ADDRESS, normalized)
            putLong(
                TORRSERVER_SELECTION_REVISION,
                settingsPrefs.getLong(TORRSERVER_SELECTION_REVISION, 0L) + 1L,
            )
        }
    }

    override fun onCleared() {
        settingsPrefs.unregisterOnSharedPreferenceChangeListener(settingsListener)
        torrserverRepository.destroy()
        // No super.onCleared(): ViewModel.onCleared() is an empty no-op, and calling it
        // only produced an "EmptySuperCall" compiler warning.
    }

    private fun updateState(block: MovieUiState.() -> MovieUiState) {
        while (true) {
            val current = _uiState.value
            val updated = current.block()
            if (updated === current) return
            if (_uiState.compareAndSet(current, updated)) {
                persistUiStateChanges(current, updated)
                return
            }
        }
    }

    private fun updateIfCurrent(generation: Long, block: MovieUiState.() -> MovieUiState) {
        while (generation == searchGeneration.get()) {
            val current = _uiState.value
            val updated = current.block()
            if (updated === current) return
            if (generation == searchGeneration.get() && _uiState.compareAndSet(current, updated)) {
                persistUiStateChanges(current, updated)
                return
            }
        }
    }

    private fun persistUiStateChanges(previous: MovieUiState, updated: MovieUiState) {
        if (previous.searchQuery != updated.searchQuery) {
            savedStateHandle[KEY_SEARCH_QUERY] = updated.searchQuery
        }
        if (previous.currentPage != updated.currentPage) {
            savedStateHandle[KEY_CURRENT_PAGE] = updated.currentPage
        }
        if (previous.selectedGenre != updated.selectedGenre) {
            savedStateHandle[KEY_SELECTED_GENRE] = updated.selectedGenre
        }
        if (previous.selectedYear != updated.selectedYear) {
            savedStateHandle[KEY_SELECTED_YEAR] = updated.selectedYear
        }
        if (previous.selectedQuality != updated.selectedQuality) {
            savedStateHandle[KEY_SELECTED_QUALITY] = updated.selectedQuality
        }
        if (previous.selectedRating != updated.selectedRating) {
            savedStateHandle[KEY_SELECTED_RATING] = updated.selectedRating
        }
        if (previous.isSeriesMode != updated.isSeriesMode) {
            savedStateHandle[KEY_SERIES_MODE] = updated.isSeriesMode
        }
        if (previous.isHistoryMode != updated.isHistoryMode) {
            savedStateHandle[KEY_HISTORY_MODE] = updated.isHistoryMode
        }
        if (previous.isFavoritesMode != updated.isFavoritesMode) {
            savedStateHandle[KEY_FAVORITES_MODE] = updated.isFavoritesMode
        }
    }

    private fun persistSelectedMovie(movie: Movie) {
        val generation = selectionGeneration.incrementAndGet()
        viewModelScope.launch(Dispatchers.IO) {
            // A newer write already superseded this one: skip the JSON serialization
            // entirely instead of building a string the generation check would discard.
            if (generation != selectionGeneration.get()) return@launch
            val json = gson.toJson(movie)
            if (json.length > MAX_SELECTED_MOVIE_JSON_CHARS) return@launch
            selectionWriteMutex.withLock {
                if (generation == selectionGeneration.get()) {
                    selectionPrefs.edit(commit = true) {
                        putString(SELECTED_MOVIE_JSON, json)
                    }
                }
            }
        }
    }

    private fun loadSelectedMovieFromPrefs(): Movie? {
        val json = selectionPrefs.getString(SELECTED_MOVIE_JSON, null)
            ?.takeIf { it.length in 1..MAX_SELECTED_MOVIE_JSON_CHARS }
            ?: return null
        return runCatching { gson.fromJson(json, Movie::class.java) }
            .getOrNull()
            ?.let(CatalogueSanitizer::movie)
    }

    private suspend fun ensureCurrent(generation: Long) {
        coroutineContext.ensureActive()
        if (generation != searchGeneration.get()) throw CancellationException("Superseded movie search")
    }

    private fun normalizePage(page: Int): Int = page.coerceIn(1, MAX_CATALOGUE_PAGE)

    private companion object {
        const val TAG = "MovieViewModel"
        const val SETTINGS_PREFS = "settings"
        const val APP_PREFS = "app_prefs"
        const val APP_LANGUAGE = "app_language"
        const val SELECTION_PREFS = "selection_prefs"
        const val SELECTED_MOVIE_JSON = "selected_movie_json"
        const val SEARCH_HISTORY_PREFS = "search_history_prefs"
        const val SEARCH_HISTORY_JSON = "search_history_json"
        const val TORRSERVER_ADDRESS = "torrserver_address"
        const val TORRSERVER_SELECTION_REVISION = "torrserver_selection_revision"
        const val API_CACHE_ENTRIES = 100
        const val MAX_CATALOGUE_PAGE = 500
        const val MAX_SEARCH_QUERY_CHARS = 200
        const val MAX_FILTER_CHARS = 60
        const val MAX_PENDING_URL_CHARS = 2_048
        const val MAX_SEARCH_HISTORY_ITEMS = 12
        const val MAX_SEARCH_HISTORY_JSON_CHARS = 8_192
        const val MAX_SELECTED_MOVIE_JSON_CHARS = 100_000

        const val KEY_SEARCH_QUERY = "searchQuery"
        const val KEY_CURRENT_PAGE = "currentPage"
        const val KEY_SELECTED_GENRE = "selectedGenre"
        const val KEY_SELECTED_YEAR = "selectedYear"
        const val KEY_SELECTED_QUALITY = "selectedQuality"
        const val KEY_SELECTED_RATING = "selectedRating"
        const val KEY_SERIES_MODE = "isSeriesMode"
        const val KEY_HISTORY_MODE = "isHistoryMode"
        const val KEY_FAVORITES_MODE = "isFavoritesMode"
        const val KEY_SELECTED_MOVIE = "selectedMovieJson"
        const val KEY_PENDING_URL = "pendingUrl"

        val WHITESPACE_PATTERN = Regex("\\s+")
    }
}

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
import io.github.flavyu22.movietorrentsearchtv.config.RemoteHosts
import io.github.flavyu22.movietorrentsearchtv.data.library.LibraryBackupCodec
import io.github.flavyu22.movietorrentsearchtv.data.library.LibraryBackupFiles
import io.github.flavyu22.movietorrentsearchtv.data.library.LibraryRepository
import io.github.flavyu22.movietorrentsearchtv.data.library.PlaybackProgress
import io.github.flavyu22.movietorrentsearchtv.data.scraper.ytsMirrorPool
import io.github.flavyu22.movietorrentsearchtv.data.metadata.TitleInfoRepository
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TitleInfo
import io.github.flavyu22.movietorrentsearchtv.model.TmdbSeries
import io.github.flavyu22.movietorrentsearchtv.model.TmdbSeriesResponse
import io.github.flavyu22.movietorrentsearchtv.model.Torrent
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverEndpoint
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverRepository
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueMerger
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueSanitizer
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueSearchRanking
import io.github.flavyu22.movietorrentsearchtv.util.MovieIds
import io.github.flavyu22.movietorrentsearchtv.util.RemoteUrlPolicy
import io.github.flavyu22.movietorrentsearchtv.util.SeriesCatalogBuilder
import io.github.flavyu22.movietorrentsearchtv.util.TmdbLocale
import io.github.flavyu22.movietorrentsearchtv.util.awaitBothWithEarlyResult
import io.github.flavyu22.movietorrentsearchtv.api.AppGson
import com.google.gson.reflect.TypeToken
import io.github.flavyu22.movietorrentsearchtv.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

class MovieViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    enum class CatalogueIssue {
        NETWORK,
        TMDB_NOT_CONFIGURED,
        PARTIAL_RESULTS,
    }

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
    )

    private sealed interface SourceFetch<out T> {
        data class Success<T>(val value: T) : SourceFetch<T>
        data class Failure(val cause: Exception) : SourceFetch<Nothing>
    }

    private data class CataloguePage(
        val movies: List<Movie>,
        val issue: CatalogueIssue? = null,
    )

    private val gson = AppGson.instance
    private val settingsPrefs = application.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
    private val appPrefs = application.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
    private val library = LibraryRepository.get(application)
    private val titleInfos = TitleInfoRepository.get(application)
    private val selectionPrefs = application.getSharedPreferences(SELECTION_PREFS, Context.MODE_PRIVATE)
    private val searchHistoryPrefs = application.getSharedPreferences(SEARCH_HISTORY_PREFS, Context.MODE_PRIVATE)
    private val apiService by lazy { RetrofitClient.getInstance(application) }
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
    private val tmdbConfigured get() = tmdbApiKey.isNotBlank()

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

        val cacheKey = cacheKey(state)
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
                    fetchSeries(state)
                } else {
                    fetchMovies(state) { early ->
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

    private suspend fun fetchSeries(state: MovieUiState): CataloguePage =
        withTimeoutOrNull(TMDB_TOTAL_TIMEOUT_MS) {
            fetchSeriesWithinTimeout(state)
        } ?: throw IOException("TMDB catalogue request timed out")

    /**
     * Fallback series catalogue used when TMDB is not configured: a text query is
     * searched across The Pirate Bay and restricted to the TV-show category, while
     * an empty query browses the TV category directly. Rows are grouped per show
     * (no posters or ratings are available from this source).
     */
    private suspend fun fetchTpbSeriesFallback(state: MovieUiState): List<Movie> =
        withTimeoutOrNull(YTS_TOTAL_TIMEOUT_MS) {
            val query = state.searchQuery.trim()
            val response = withRetry {
                apiService.searchPirateBay(query.ifBlank { "category:205" })
            }
            SeriesCatalogBuilder.buildCatalogue(response, query, PAGE_SIZE)
                .ifEmpty { throw SearchUnavailableException() }
        } ?: throw IOException("TPB series catalogue request timed out")

    private suspend fun fetchSeriesWithinTimeout(state: MovieUiState): CataloguePage = coroutineScope {
        if (!tmdbConfigured) {
            // Without a TMDB key the series catalogue would be a blank error screen.
            // The Pirate Bay TV category still yields a usable, poster-less fallback
            // listing the shows behind the most recent TV releases.
            return@coroutineScope CataloguePage(
                movies = fetchTpbSeriesFallback(state),
                issue = CatalogueIssue.TMDB_NOT_CONFIGURED,
            )
        }
        val startPage = (state.currentPage - 1) * TMDB_PAGES_PER_APP_PAGE + 1
        val english = async {
            fetchEnglishSearchPage(state) { query, year ->
                apiService.searchTmdbSeries(
                    apiKey = tmdbApiKey,
                    query = query,
                    year = year,
                    language = ENGLISH_TMDB_LANGUAGE,
                )
            }
        }
        val outcomes = (0 until TMDB_PAGES_PER_APP_PAGE).map { offset ->
            async {
                captureSource {
                    val response = withRetry {
                        if (state.searchQuery.isNotBlank()) {
                            apiService.searchTmdbSeries(
                                apiKey = tmdbApiKey,
                                query = state.searchQuery.trim(),
                                page = startPage + offset,
                                year = selectedYear(state),
                                language = tmdbLanguage()
                            )
                        } else {
                            apiService.discoverTmdbSeries(
                                apiKey = tmdbApiKey,
                                page = startPage + offset,
                                year = selectedYear(state),
                                genre = Mapper.genreId(state.selectedGenre, true)?.toString(),
                                voteAverageGte = selectedRating(state),
                                voteCountGte = null, // Eliminat complet pragul de voturi pentru a garanta rezultate
                                dateLte = null,
                                sortBy = "popularity.desc",
                                language = tmdbLanguage()
                            )
                        }
                    }
                    response.results.orEmpty()
                        .asSequence()
                        .take(MAX_CATALOGUE_RESPONSE_ITEMS)
                        .filter { Mapper.matchesTmdbFilters(it, state, true) }
                        .toList()
                }
            }
        }.awaitAll()
        val movies = rankedTmdbMovies(successfulValuesOrThrow(outcomes).flatten(), state, true, english.await())
            .distinctBy(Movie::id)
            .take(PAGE_SIZE)
        CataloguePage(
            movies = movies,
            issue = CatalogueIssue.PARTIAL_RESULTS.takeIf {
                outcomes.any { outcome -> outcome is SourceFetch.Failure }
            },
        )
    }

    /**
     * Loads YTS and TMDB together. When one is much slower, [onEarly] receives the other's
     * films, and the late ones are then added without moving what is already on screen.
     */
    private suspend fun fetchMovies(
        state: MovieUiState,
        onEarly: (List<Movie>) -> Unit,
    ): CataloguePage = coroutineScope {
        val searching = state.searchQuery.isNotBlank()
        val ytsDeferred = async {
            captureSource {
                val found = fetchYtsMovies(state)
                if (searching) CatalogueSearchRanking.rankByTitle(found, state.searchQuery) else found
            }
        }
        val tmdbDeferred = if (state.selectedQuality != "All") {
            null
        } else async {
            if (tmdbConfigured) captureSource {
                withTimeoutOrNull(TMDB_TOTAL_TIMEOUT_MS) { fetchTmdbMovies(state) }
                    ?: throw IOException("TMDB catalogue request timed out")
            }
            else SourceFetch.Failure(TmdbNotConfiguredException())
        }
        var shown: List<Movie>? = null
        var tmdbShown = false
        if (tmdbDeferred != null) {
            awaitBothWithEarlyResult(
                first = tmdbDeferred,
                second = ytsDeferred,
                graceAfterFirstMs = CATALOGUE_GRACE_MS,
                // YTS cannot tell a famous film from an obscure one, so a search gives TMDB,
                // which decides the order, more time.
                graceAfterSecondMs = if (searching) SEARCH_TMDB_GRACE_MS else CATALOGUE_GRACE_MS,
            ) { outcome, isTmdb ->
                val early = (outcome as? SourceFetch.Success)?.value.orEmpty()
                if (early.isNotEmpty()) {
                    tmdbShown = isTmdb
                    shown = CatalogueMerger.merge(early, emptyList())
                        .take(PAGE_SIZE)
                        .also(onEarly)
                }
            }
        }
        val ytsOutcome = ytsDeferred.await()
        val tmdbOutcome = tmdbDeferred?.await()
        if (ytsOutcome is SourceFetch.Failure &&
            (tmdbOutcome == null || tmdbOutcome is SourceFetch.Failure)
        ) {
            throw SearchUnavailableException()
        }

        val yts = (ytsOutcome as? SourceFetch.Success)?.value.orEmpty()
        val tmdb = (tmdbOutcome as? SourceFetch.Success)?.value.orEmpty()
        val alreadyShown = shown
        val movies = when {
            alreadyShown != null ->
                CatalogueMerger.extend(alreadyShown, if (tmdbShown) yts else tmdb)
            searching -> CatalogueMerger.merge(tmdb, yts).take(PAGE_SIZE)
            else -> CatalogueMerger.merge(yts, tmdb).take(PAGE_SIZE)
        }
        val issue = when {
            tmdbOutcome is SourceFetch.Failure &&
                tmdbOutcome.cause is TmdbNotConfiguredException &&
                ytsOutcome is SourceFetch.Success -> CatalogueIssue.TMDB_NOT_CONFIGURED
            ytsOutcome is SourceFetch.Failure || tmdbOutcome is SourceFetch.Failure ->
                CatalogueIssue.PARTIAL_RESULTS
            else -> null
        }
        CataloguePage(movies = movies, issue = issue)
    }

    private suspend fun fetchYtsMovies(state: MovieUiState): List<Movie> =
        withTimeoutOrNull(YTS_TOTAL_TIMEOUT_MS) {
            ytsMirrorPool.fetch { domain -> fetchYtsFromMirror(domain, state) }
        } ?: throw IOException("YTS catalogue request timed out")

    private suspend fun fetchYtsFromMirror(
        domain: String,
        state: MovieUiState,
    ): List<Movie> {
        val query = state.searchQuery.trim()
        val year = selectedYear(state)
        val finalQuery = when {
            query.isNotEmpty() && year != null -> "$query $year"
            query.isNotEmpty() -> query
            else -> null
        }
        val response = withTimeoutOrNull(YTS_MIRROR_TIMEOUT_MS) {
            apiService.searchMovies(
                url = "$domain/api/v2/list_movies.json",
                query = finalQuery,
                genre = state.selectedGenre.takeUnless { it == "All" }
                    ?.lowercase(Locale.ROOT),
                quality = state.selectedQuality.takeUnless { it == "All" },
                minimumRating = selectedRating(state)?.toInt(),
                page = state.currentPage,
                limit = PAGE_SIZE,
                sortBy = if (state.searchQuery.isBlank()) "date_added" else "year",
                orderBy = "desc",
            )
        } ?: throw IOException("YTS mirror request timed out")
        if (!response.status.equals("ok", ignoreCase = true)) {
            throw IOException("YTS mirror returned a non-success status")
        }
        return response.data?.movies.orEmpty()
            .asSequence()
            .take(MAX_CATALOGUE_RESPONSE_ITEMS)
            .mapNotNull { CatalogueSanitizer.movie(it, requirePositiveId = true) }
            .filter { Mapper.matchesYtsFilters(it, state) }
            .toList()
    }

    private suspend fun fetchTmdbMovies(state: MovieUiState): List<Movie> = coroutineScope {
        val startPage = (state.currentPage - 1) * TMDB_PAGES_PER_APP_PAGE + 1
        val english = async {
            fetchEnglishSearchPage(state) { query, year ->
                apiService.searchTmdbMovies(
                    apiKey = tmdbApiKey,
                    query = query,
                    year = year,
                    language = ENGLISH_TMDB_LANGUAGE,
                )
            }
        }
        val outcomes = (0 until TMDB_PAGES_PER_APP_PAGE).map { offset ->
            async {
                captureSource {
                    val response = withRetry {
                        if (state.searchQuery.isNotBlank()) {
                            apiService.searchTmdbMovies(
                                apiKey = tmdbApiKey,
                                query = state.searchQuery.trim(),
                                page = startPage + offset,
                                year = selectedYear(state),
                                language = tmdbLanguage()
                            )
                        } else {
                            apiService.discoverTmdbMovies(
                                apiKey = tmdbApiKey,
                                page = startPage + offset,
                                year = selectedYear(state),
                                genre = Mapper.genreId(state.selectedGenre, false)?.toString(),
                                voteAverageGte = selectedRating(state),
                                voteCountGte = MIN_MOVIE_VOTE_COUNT,
                                releaseDateLte = todayUtc(),
                                sortBy = "popularity.desc",
                                language = tmdbLanguage()
                            )
                        }
                    }
                    response.results.orEmpty()
                        .asSequence()
                        .take(MAX_CATALOGUE_RESPONSE_ITEMS)
                        .filter { Mapper.matchesTmdbFilters(it, state, false) }
                        .toList()
                }
            }
        }.awaitAll()
        rankedTmdbMovies(successfulValuesOrThrow(outcomes).flatten(), state, false, english.await())
    }

    /**
     * First page of the same text search in English, only for other app languages. Best effort:
     * a failure or timeout leaves the localized results as they are.
     */
    private suspend fun fetchEnglishSearchPage(
        state: MovieUiState,
        request: suspend (query: String, year: String?) -> TmdbSeriesResponse,
    ): List<TmdbSeries> {
        val query = state.searchQuery.trim()
        if (query.isEmpty() || state.currentPage != 1 || tmdbLanguage() == ENGLISH_TMDB_LANGUAGE) {
            return emptyList()
        }
        val outcome = captureSource {
            withTimeoutOrNull(ENGLISH_SEARCH_TIMEOUT_MS) {
                request(query, selectedYear(state)).results
            }
        }
        return (outcome as? SourceFetch.Success)?.value.orEmpty()
            .take(MAX_CATALOGUE_RESPONSE_ITEMS)
    }

    /** Text searches are re-ranked; browsing keeps TMDB's own popularity order. */
    private fun rankedTmdbMovies(
        results: List<TmdbSeries>,
        state: MovieUiState,
        isSeries: Boolean,
        english: List<TmdbSeries>,
    ): List<Movie> {
        val query = state.searchQuery.trim()
        val ordered = if (query.isEmpty()) {
            results
        } else {
            CatalogueSearchRanking.rankTmdb(
                results,
                query,
                english.filter { Mapper.matchesTmdbFilters(it, state, isSeries) },
            )
        }
        val englishTitles = english.associate { it.id to it.name }
        return ordered.mapNotNull {
            CatalogueSanitizer.movie(
                Mapper.mapTmdbToMovie(it, isSeries)
                    .copy(englishTitle = CatalogueSanitizer.text(englishTitles[it.id], CatalogueSanitizer.MAX_TITLE_CHARS)),
            )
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

    private suspend fun <T> captureSource(block: suspend () -> T): SourceFetch<T> = try {
        SourceFetch.Success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        SourceFetch.Failure(failure)
    }

    private fun <T> successfulValuesOrThrow(outcomes: List<SourceFetch<T>>): List<T> {
        val successes = outcomes.mapNotNull { (it as? SourceFetch.Success)?.value }
        if (successes.isEmpty() && outcomes.any { it is SourceFetch.Failure }) {
            throw SearchUnavailableException()
        }
        return successes
    }

    private suspend fun <T> withRetry(attempts: Int = 2, block: suspend () -> T): T {
        require(attempts > 0)
        var lastFailure: Exception? = null
        repeat(attempts) { attempt ->
            try {
                return block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                lastFailure = failure
                if (attempt < attempts - 1) delay(RETRY_DELAY_MS)
            }
        }
        throw lastFailure ?: SearchUnavailableException()
    }

    private fun selectedYear(state: MovieUiState): String? = state.selectedYear
        .takeUnless { it == "All" }
        ?.takeIf { it.matches(FOUR_DIGIT_YEAR) }

    private fun selectedRating(state: MovieUiState): Float? = state.selectedRating
        .removeSuffix("+")
        .toFloatOrNull()
        ?.coerceIn(0f, 10f)

    private fun tmdbLanguage(): String =
        TmdbLocale.fromAppLanguage(appPrefs.getString(APP_LANGUAGE, "EN"))

    /**
     * Today's UTC date, formatted once per calendar day.
     *
     * [SimpleDateFormat] re-parses its pattern and allocates a calendar plus a
     * DateFormatSymbols pair on every construction, and this ran once per TMDB catalogue
     * request. The value can only change at the UTC midnight boundary, so it is memoized on
     * the day index; the formatter itself is per-thread because SimpleDateFormat is not
     * thread-safe and catalogue fetches race YTS against TMDB.
     */
    private val utcDayFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    private val utcTodayCache = java.util.concurrent.atomic.AtomicReference(Pair(-1L, ""))

    private fun todayUtc(): String {
        val dayIndex = System.currentTimeMillis() / UTC_DAY_MILLIS
        val cached = utcTodayCache.get()
        if (cached.first == dayIndex) return cached.second
        val formatted = utcDayFormatter.get()!!.format(Date())
        utcTodayCache.set(Pair(dayIndex, formatted))
        return formatted
    }

    private fun cacheKey(state: MovieUiState): String = listOf(
        CACHE_VERSION,
        state.isSeriesMode,
        state.searchQuery.trim().lowercase(Locale.ROOT),
        state.selectedGenre,
        state.selectedYear,
        state.selectedQuality,
        state.selectedRating,
        state.currentPage,
        tmdbLanguage(),
        tmdbConfigured,
    ).joinToString("|")

    private fun normalizePage(page: Int): Int = page.coerceIn(1, MAX_CATALOGUE_PAGE)

    private object Mapper {
        fun mapTmdbToMovie(tmdb: TmdbSeries, isSeries: Boolean): Movie = Movie(
            id = MovieIds.tmdb(tmdb.id, isSeries),
            title = tmdb.name ?: tmdb.originalName,
            originalTitle = tmdb.originalName,
            localizedTitle = tmdb.name ?: tmdb.originalName,
            imdbCode = null,
            posterPath = posterUrl(tmdb.posterPath, RemoteHosts.TMDB_POSTER_GRID_BASE_URL),
            mediumPosterPath = posterUrl(tmdb.posterPath, RemoteHosts.TMDB_POSTER_GRID_BASE_URL),
            // The details pane decodes up to MAX_POSTER_DECODE_PX, so it keeps the w500 tier
            // while the grid is served w342 (see RemoteHosts.TMDB_POSTER_GRID_BASE_URL).
            largePosterPath = posterUrl(tmdb.posterPath, RemoteHosts.TMDB_POSTER_BASE_URL),
            year = tmdb.firstAirDate?.take(4)?.toIntOrNull(),
            ytTrailerCode = null,
            genres = tmdb.genreIds?.map { genreName(it, isSeries) },
            rating = tmdb.voteAverage,
            torrents = null,
            isSeries = isSeries,
            tmdbId = tmdb.id
        )

        /** Builds a TMDB artwork URL for the requested size tier. */
        private fun posterUrl(path: String?, base: String): String? =
            path?.let { base + it.removePrefix("/") }

        fun genreId(genre: String, isSeries: Boolean): Int? = when (genre) {
            "Action" -> if (isSeries) 10759 else 28
            "Adventure" -> if (isSeries) 10759 else 12
            "Animation" -> 16
            "Comedy" -> 35
            "Crime" -> 80
            "Documentary" -> 99
            "Drama" -> 18
            "Family" -> 10751
            "Fantasy" -> if (isSeries) 10765 else 14
            "History" -> 36
            "Horror" -> 27
            "Music" -> 10402
            "Mystery" -> 9648
            "Romance" -> 10749
            "Sci-Fi" -> if (isSeries) 10765 else 878
            "Thriller" -> 53
            "War" -> if (isSeries) 10768 else 10752
            "Western" -> 37
            else -> null
        }

        fun matchesTmdbFilters(item: TmdbSeries, state: MovieUiState, isSeries: Boolean): Boolean {
            val expectedGenre = genreId(state.selectedGenre, isSeries)
            if (expectedGenre != null && expectedGenre !in item.genreIds.orEmpty()) return false
            val minimumRating = state.selectedRating.removeSuffix("+").toDoubleOrNull()
            if (minimumRating != null && (item.voteAverage ?: 0.0) < minimumRating) return false
            val expectedYear = state.selectedYear.takeUnless { it == "All" }?.toIntOrNull()
            if (expectedYear != null && item.firstAirDate?.take(4)?.toIntOrNull() != expectedYear) return false
            return true
        }

        fun matchesYtsFilters(movie: Movie, state: MovieUiState): Boolean {
            val expectedYear = state.selectedYear.takeUnless { it == "All" }?.toIntOrNull()
            if (expectedYear != null && movie.year != expectedYear) return false
            val minimumRating = state.selectedRating.removeSuffix("+").toDoubleOrNull()
            if (minimumRating != null && (movie.rating ?: 0.0) < minimumRating) return false
            if (state.selectedGenre != "All" && movie.genres.orEmpty().none {
                    it.equals(state.selectedGenre, ignoreCase = true)
                }
            ) return false
            if (state.selectedQuality != "All" && movie.torrents.orEmpty().none {
                    it.quality.equals(state.selectedQuality, ignoreCase = true)
                }
            ) return false
            return true
        }

        private fun genreName(id: Int, isSeries: Boolean): String = when (id) {
            28, 10759 -> if (isSeries) "Action & Adventure" else "Action"
            12 -> "Adventure"
            16 -> "Animation"
            35 -> "Comedy"
            80 -> "Crime"
            18 -> "Drama"
            14, 10765 -> if (isSeries) "Sci-Fi & Fantasy" else "Fantasy"
            27 -> "Horror"
            878 -> "Sci-Fi"
            53 -> "Thriller"
            99 -> "Documentary"
            10751 -> "Family"
            36 -> "History"
            10752, 10768 -> if (isSeries) "War & Politics" else "War"
            37 -> "Western"
            10402 -> "Music"
            9648 -> "Mystery"
            10749 -> "Romance"
            else -> if (isSeries) "TV" else "Movie"
        }
    }

    private class SearchUnavailableException : IOException("All movie sources failed")
    private class TmdbNotConfiguredException : IllegalStateException("TMDB is not configured")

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
        const val CACHE_VERSION = "v9"
        const val API_CACHE_ENTRIES = 100
        const val PAGE_SIZE = 48 // 8 full rows of the 6-column grid; 49 left one poster alone on the last row
        const val MAX_CATALOGUE_PAGE = 500
        private const val UTC_DAY_MILLIS = 24L * 60L * 60L * 1_000L
        const val MAX_CATALOGUE_RESPONSE_ITEMS = 100
        const val MAX_SEARCH_QUERY_CHARS = 200
        const val MAX_FILTER_CHARS = 60
        const val MAX_PENDING_URL_CHARS = 2_048
        const val TMDB_PAGES_PER_APP_PAGE = 2
        const val MIN_MOVIE_VOTE_COUNT = 50
        const val MIN_TV_VOTE_COUNT = 20
        const val MAX_SEARCH_HISTORY_ITEMS = 12
        const val MAX_SEARCH_HISTORY_JSON_CHARS = 8_192
        const val MAX_SELECTED_MOVIE_JSON_CHARS = 100_000
        const val RETRY_DELAY_MS = 500L
        /** How long a ready catalogue waits for the other one before it is shown alone. */
        const val CATALOGUE_GRACE_MS = 1_200L
        const val SEARCH_TMDB_GRACE_MS = 5_000L
        const val YTS_TOTAL_TIMEOUT_MS = 30_000L
        const val YTS_MIRROR_TIMEOUT_MS = 7_000L
        const val ENGLISH_TMDB_LANGUAGE = "en-US"
        const val ENGLISH_SEARCH_TIMEOUT_MS = 4_000L
        const val TMDB_TOTAL_TIMEOUT_MS = 30_000L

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
        val FOUR_DIGIT_YEAR = Regex("(?:19|20)\\d{2}")
    }
}

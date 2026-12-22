package io.github.flavyu22.movietorrentsearchtv.repository

import io.github.flavyu22.movietorrentsearchtv.config.RemoteHosts
import io.github.flavyu22.movietorrentsearchtv.data.scraper.ytsMirrorPool
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TmdbSeries
import io.github.flavyu22.movietorrentsearchtv.model.TmdbSeriesResponse
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueMerger
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueSanitizer
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueSearchRanking
import io.github.flavyu22.movietorrentsearchtv.util.MovieIds
import io.github.flavyu22.movietorrentsearchtv.util.SeriesCatalogBuilder
import io.github.flavyu22.movietorrentsearchtv.util.awaitBothWithEarlyResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import io.github.flavyu22.movietorrentsearchtv.api.MovieApiService

enum class CatalogueIssue {
    NETWORK,
    TMDB_NOT_CONFIGURED,
    PARTIAL_RESULTS,
}

/** What the home screen asks for; "All" means no filter. */
data class CatalogueQuery(
    val searchQuery: String = "",
    val selectedGenre: String = "All",
    val selectedYear: String = "All",
    val selectedQuality: String = "All",
    val selectedRating: String = "All",
    val currentPage: Int = 1,
    val isSeriesMode: Boolean = false,
)

data class CataloguePage(
    val movies: List<Movie>,
    val issue: CatalogueIssue? = null,
)

class SearchUnavailableException : IOException("All movie sources failed")
class TmdbNotConfiguredException : IllegalStateException("TMDB is not configured")

/** Loads one page of films or series from YTS, TMDB and, without a TMDB key, The Pirate Bay. */
class CatalogueRepository(
    private val api: () -> MovieApiService,
    private val apiKey: () -> String,
    private val language: () -> String,
) {
    private val tmdbApiKey get() = apiKey()
    private val tmdbConfigured get() = tmdbApiKey.isNotBlank()
    private fun tmdbLanguage(): String = language()

    private sealed interface SourceFetch<out T> {
        data class Success<T>(val value: T) : SourceFetch<T>
        data class Failure(val cause: Exception) : SourceFetch<Nothing>
    }

    suspend fun fetchSeries(state: CatalogueQuery): CataloguePage =
        withTimeoutOrNull(TMDB_TOTAL_TIMEOUT_MS) {
            fetchSeriesWithinTimeout(state)
        } ?: throw IOException("TMDB catalogue request timed out")

    /**
     * Fallback series catalogue used when TMDB is not configured: a text query is
     * searched across The Pirate Bay and restricted to the TV-show category, while
     * an empty query browses the TV category directly. Rows are grouped per show
     * (no posters or ratings are available from this source).
     */
    private suspend fun fetchTpbSeriesFallback(state: CatalogueQuery): List<Movie> =
        withTimeoutOrNull(YTS_TOTAL_TIMEOUT_MS) {
            val query = state.searchQuery.trim()
            val response = withRetry {
                api().searchPirateBay(query.ifBlank { "category:205" })
            }
            SeriesCatalogBuilder.buildCatalogue(response, query, PAGE_SIZE)
                .ifEmpty { throw SearchUnavailableException() }
        } ?: throw IOException("TPB series catalogue request timed out")

    private suspend fun fetchSeriesWithinTimeout(state: CatalogueQuery): CataloguePage = coroutineScope {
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
                api().searchTmdbSeries(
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
                            api().searchTmdbSeries(
                                apiKey = tmdbApiKey,
                                query = state.searchQuery.trim(),
                                page = startPage + offset,
                                year = selectedYear(state),
                                language = tmdbLanguage()
                            )
                        } else {
                            api().discoverTmdbSeries(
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
    suspend fun fetchMovies(
        state: CatalogueQuery,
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
            // Not shortened: the next page asks both sources for new films, so a film left out
            // here would never be shown.
            searching -> CatalogueMerger.merge(tmdb, yts)
            else -> CatalogueMerger.merge(yts, tmdb)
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

    private suspend fun fetchYtsMovies(state: CatalogueQuery): List<Movie> =
        withTimeoutOrNull(YTS_TOTAL_TIMEOUT_MS) {
            ytsMirrorPool.fetch { domain -> fetchYtsFromMirror(domain, state) }
        } ?: throw IOException("YTS catalogue request timed out")

    private suspend fun fetchYtsFromMirror(
        domain: String,
        state: CatalogueQuery,
    ): List<Movie> {
        val query = state.searchQuery.trim()
        val year = selectedYear(state)
        val finalQuery = when {
            query.isNotEmpty() && year != null -> "$query $year"
            query.isNotEmpty() -> query
            else -> null
        }
        val response = withTimeoutOrNull(YTS_MIRROR_TIMEOUT_MS) {
            api().searchMovies(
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

    private suspend fun fetchTmdbMovies(state: CatalogueQuery): List<Movie> = coroutineScope {
        val startPage = (state.currentPage - 1) * TMDB_PAGES_PER_APP_PAGE + 1
        val english = async {
            fetchEnglishSearchPage(state) { query, year ->
                api().searchTmdbMovies(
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
                            api().searchTmdbMovies(
                                apiKey = tmdbApiKey,
                                query = state.searchQuery.trim(),
                                page = startPage + offset,
                                year = selectedYear(state),
                                language = tmdbLanguage()
                            )
                        } else {
                            api().discoverTmdbMovies(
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
        state: CatalogueQuery,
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
        state: CatalogueQuery,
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

    private fun selectedYear(state: CatalogueQuery): String? = state.selectedYear
        .takeUnless { it == "All" }
        ?.takeIf { it.matches(FOUR_DIGIT_YEAR) }

    private fun selectedRating(state: CatalogueQuery): Float? = state.selectedRating
        .removeSuffix("+")
        .toFloatOrNull()
        ?.coerceIn(0f, 10f)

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

    fun cacheKey(state: CatalogueQuery): String = listOf(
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

        fun matchesTmdbFilters(item: TmdbSeries, state: CatalogueQuery, isSeries: Boolean): Boolean {
            val expectedGenre = genreId(state.selectedGenre, isSeries)
            if (expectedGenre != null && expectedGenre !in item.genreIds.orEmpty()) return false
            val minimumRating = state.selectedRating.removeSuffix("+").toDoubleOrNull()
            if (minimumRating != null && (item.voteAverage ?: 0.0) < minimumRating) return false
            val expectedYear = state.selectedYear.takeUnless { it == "All" }?.toIntOrNull()
            if (expectedYear != null && item.firstAirDate?.take(4)?.toIntOrNull() != expectedYear) return false
            return true
        }

        fun matchesYtsFilters(movie: Movie, state: CatalogueQuery): Boolean {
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

    private companion object {
        const val CACHE_VERSION = "v9"
        const val PAGE_SIZE = 48 // 8 full rows of the 6-column grid; 49 left one poster alone on the last row
        private const val UTC_DAY_MILLIS = 24L * 60L * 60L * 1_000L
        const val MAX_CATALOGUE_RESPONSE_ITEMS = 100
        const val TMDB_PAGES_PER_APP_PAGE = 2
        const val MIN_MOVIE_VOTE_COUNT = 50
        const val RETRY_DELAY_MS = 500L
        /** How long a ready catalogue waits for the other one before it is shown alone. */
        const val CATALOGUE_GRACE_MS = 1_200L
        const val SEARCH_TMDB_GRACE_MS = 5_000L
        const val YTS_TOTAL_TIMEOUT_MS = 30_000L
        const val YTS_MIRROR_TIMEOUT_MS = 7_000L
        const val ENGLISH_TMDB_LANGUAGE = "en-US"
        const val ENGLISH_SEARCH_TIMEOUT_MS = 4_000L
        const val TMDB_TOTAL_TIMEOUT_MS = 30_000L
        val FOUR_DIGIT_YEAR = Regex("(?:19|20)\\d{2}")
    }
}

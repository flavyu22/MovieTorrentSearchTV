package io.github.flavyu22.movietorrentsearchtv.data.metadata

import android.content.Context
import io.github.flavyu22.movietorrentsearchtv.BuildConfig
import io.github.flavyu22.movietorrentsearchtv.api.MovieApiService
import io.github.flavyu22.movietorrentsearchtv.api.RetrofitClient
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TitleInfo
import io.github.flavyu22.movietorrentsearchtv.model.TmdbInfoResponse
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueSanitizer
import io.github.flavyu22.movietorrentsearchtv.util.TmdbLocale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Descriptions, seasons and episode names from TMDB, in the app language. Everything here only
 * decorates a page, so a failure is an empty answer, and is asked again the next time.
 */
class TitleInfoRepository internal constructor(
    private val api: () -> MovieApiService,
    private val apiKey: () -> String,
    private val language: () -> String,
) {
    private val infos = LruCache<TitleInfo>()
    private val seasons = LruCache<Map<Int, String>>()

    suspend fun info(movie: Movie): TitleInfo? {
        val key = apiKey().ifBlank { return null }
        val locale = language()
        return bestEffort {
            infos.getOrLoad("${movie.id}|$locale") {
                val type = if (movie.isSeries) "tv" else "movie"
                val id = movie.tmdbId ?: findTmdbId(movie, key) ?: return@bestEffort null
                val localized = api().getTmdbInfo(type, id, key, locale)
                // TMDB leaves the text empty when nobody translated it.
                val english = if (localized.overview.isNullOrBlank() && locale != ENGLISH) {
                    bestEffort { api().getTmdbInfo(type, id, key, ENGLISH).overview }
                } else {
                    null
                }
                toInfo(localized, english)
            }
        }
    }

    /** Episode number to name. Placeholders such as "Episode 3" are left out. */
    suspend fun episodeNames(movie: Movie, season: Int): Map<Int, String> {
        val id = movie.tmdbId?.takeIf { movie.isSeries } ?: return emptyMap()
        val key = apiKey().ifBlank { return emptyMap() }
        val locale = language()
        return bestEffort {
            seasons.getOrLoad("$id|$season|$locale") {
                api().getTmdbSeason(id, season, key, locale).episodes.orEmpty()
                    .mapNotNull { episode ->
                        val number = episode?.number ?: return@mapNotNull null
                        val name = CatalogueSanitizer.text(episode.name, MAX_NAME_CHARS)
                        if (name == null || isPlaceholder(name, number)) null else number to name
                    }
                    .toMap()
            }
        }.orEmpty()
    }

    /** YTS films carry only an IMDb id. */
    private suspend fun findTmdbId(movie: Movie, key: String): Long? {
        val imdbId = movie.imdbCode ?: return null
        val found = api().findTmdbTitle(imdbId, key)
        return (if (movie.isSeries) found.series else found.movies)?.firstOrNull()?.id
    }

    private suspend fun <T> bestEffort(block: suspend () -> T?): T? = try {
        withContext(Dispatchers.IO) { block() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private class LruCache<T : Any> {
        private val entries = object : LinkedHashMap<String, T>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<String, T>) = size > MAX_CACHED
        }

        suspend inline fun getOrLoad(key: String, load: () -> T): T =
            synchronized(entries) { entries[key] }
                ?: load().also { synchronized(entries) { entries[key] = it } }
    }

    companion object {
        private const val ENGLISH = "en-US"
        private const val MAX_CACHED = 60
        private const val MAX_OVERVIEW_CHARS = 2_000
        private const val MAX_NAME_CHARS = 120
        private const val MAX_SEASONS = 100
        private const val MAX_RUNTIME_MINUTES = 1_000
        private val WHITESPACE = Regex("\\s+")
        private val PLACEHOLDER = Regex("\\p{L}+\\s+(\\d+)")

        internal fun toInfo(response: TmdbInfoResponse, englishOverview: String? = null) = TitleInfo(
            overview = CatalogueSanitizer.text(
                (response.overview?.ifBlank { null } ?: englishOverview)?.replace(WHITESPACE, " "),
                MAX_OVERVIEW_CHARS,
            ),
            runtimeMinutes = response.runtime?.takeIf { it in 1..MAX_RUNTIME_MINUTES },
            // Season 0 holds specials.
            seasons = response.seasons.orEmpty().take(MAX_SEASONS).mapNotNull { season ->
                val number = season?.number?.takeIf { it >= 1 } ?: return@mapNotNull null
                number to (season.episodeCount ?: 0)
            }.toMap(),
            lastAired = response.lastEpisode?.let { last ->
                val season = last.season ?: return@let null
                last.number?.let { season to it }
            },
        )

        internal fun isPlaceholder(name: String, number: Int): Boolean =
            PLACEHOLDER.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull() == number

        @Volatile
        private var instance: TitleInfoRepository? = null

        fun get(context: Context): TitleInfoRepository = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val preferences = app.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                TitleInfoRepository(
                    api = { RetrofitClient.getInstance(app) },
                    apiKey = {
                        preferences.getString("tmdb_api_key", null)?.takeIf(String::isNotBlank)
                            ?: BuildConfig.TMDB_API_KEY
                    },
                    language = { TmdbLocale.fromAppLanguage(preferences.getString("app_language", null)) },
                ).also { instance = it }
            }
        }
    }
}

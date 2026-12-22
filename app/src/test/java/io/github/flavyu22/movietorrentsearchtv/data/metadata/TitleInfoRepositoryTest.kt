package io.github.flavyu22.movietorrentsearchtv.data.metadata

import com.google.gson.Gson
import io.github.flavyu22.movietorrentsearchtv.api.MovieApiService
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TmdbEpisode
import io.github.flavyu22.movietorrentsearchtv.model.TmdbFindResponse
import io.github.flavyu22.movietorrentsearchtv.model.TmdbFoundTitle
import io.github.flavyu22.movietorrentsearchtv.model.TmdbInfoResponse
import io.github.flavyu22.movietorrentsearchtv.model.TmdbSeasonResponse
import java.io.IOException
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitleInfoRepositoryTest {
    private val calls = mutableListOf<String>()

    private fun repository(key: String = "k", answer: (String, List<Any?>) -> Any) = TitleInfoRepository(
        api = {
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MovieApiService::class.java)) { _, method, args ->
                val values = args.orEmpty().dropLast(1)
                calls += method.name
                answer(method.name, values)
            } as MovieApiService
        },
        apiKey = { key },
        language = { "ro-RO" },
    )

    private fun title(tmdbId: Long? = null, imdb: String? = null, series: Boolean = false) = Movie(
        id = 5, title = "T", imdbCode = imdb, posterPath = null, mediumPosterPath = null, year = null,
        ytTrailerCode = null, genres = null, torrents = null, isSeries = series, tmdbId = tmdbId,
    )

    @Test
    fun untranslatedDescriptionFallsBackToEnglishOnce() = runBlocking {
        val repository = repository { _, args ->
            if ("en-US" in args) TmdbInfoResponse(overview = "A\r\n\r\nstory") else TmdbInfoResponse(overview = "", runtime = 90)
        }

        val info = repository.info(title(tmdbId = 7))!!
        repository.info(title(tmdbId = 7))

        assertEquals("A story", info.overview)
        assertEquals(90, info.runtimeMinutes)
        assertEquals(2, calls.size)
    }

    @Test
    fun ytsFilmsAreFoundByImdbId() = runBlocking {
        val repository = repository { name, args ->
            if (name == "findTmdbTitle") TmdbFindResponse(movies = listOf(TmdbFoundTitle(42)))
            else TmdbInfoResponse(overview = "Film ${args[1]}")
        }

        assertEquals("Film 42", repository.info(title(imdb = "tt0113277"))?.overview)
    }

    @Test
    fun failuresAreEmptyAndNotRemembered() = runBlocking {
        var broken = true
        val repository = repository { _, _ ->
            if (broken) throw IOException("offline") else TmdbInfoResponse(overview = "Back")
        }

        assertNull(repository.info(title(tmdbId = 7)))
        broken = false
        assertEquals("Back", repository.info(title(tmdbId = 7))?.overview)
        assertNull(repository(key = "") { _, _ -> error("not configured") }.info(title(tmdbId = 7)))
    }

    @Test
    fun placeholderEpisodeNamesAreDropped() = runBlocking {
        val repository = repository { _, _ ->
            TmdbSeasonResponse(
                listOf(
                    TmdbEpisode(1, 1, "Pilot"),
                    TmdbEpisode(1, 2, "Episodul 2"),
                    TmdbEpisode(1, 3, "Apollo 13"),
                    null,
                ),
            )
        }

        assertEquals(mapOf(1 to "Pilot", 3 to "Apollo 13"), repository.episodeNames(title(7, series = true), 1))
    }

    @Test
    fun readsTmdbJson() {
        val info = TitleInfoRepository.toInfo(
            Gson().fromJson(
                """{"overview":"x","seasons":[{"season_number":0,"episode_count":9},{"season_number":1,"episode_count":7}],
                "last_episode_to_air":{"season_number":1,"episode_number":6,"name":"n"}}""",
                TmdbInfoResponse::class.java,
            ),
        )

        assertEquals(mapOf(1 to 7), info.seasons)
        assertEquals(1 to 6, info.lastAired)
    }
}

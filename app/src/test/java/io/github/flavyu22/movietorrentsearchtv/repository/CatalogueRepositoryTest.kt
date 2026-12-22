package io.github.flavyu22.movietorrentsearchtv.repository

import io.github.flavyu22.movietorrentsearchtv.api.MovieApiService
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TmdbSeries
import io.github.flavyu22.movietorrentsearchtv.model.TmdbSeriesResponse
import io.github.flavyu22.movietorrentsearchtv.model.YtsData
import io.github.flavyu22.movietorrentsearchtv.model.YtsResponse
import java.io.IOException
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogueRepositoryTest {
    private fun tmdb(id: Long) = TmdbSeries(
        id = id, name = "Tmdb $id", originalName = "Tmdb $id", posterPath = null, firstAirDate = "2020-01-01",
        voteAverage = 7.0, overview = null, genreIds = listOf(18),
    )

    private fun yts(id: Long) = Movie(
        id = id, title = "Yts $id", imdbCode = "tt$id", posterPath = null, mediumPosterPath = null,
        year = 2020, ytTrailerCode = null, genres = listOf("Drama"), torrents = null,
    )

    private fun repository(key: String = "k", ytsWorks: Boolean = true) = CatalogueRepository(
        api = {
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MovieApiService::class.java)) { _, method, args ->
                when (method.name) {
                    "searchMovies" ->
                        if (ytsWorks) YtsResponse("ok", null, YtsData((1L..48L).map(::yts))) else throw IOException("down")
                    "discoverTmdbMovies", "discoverTmdbSeries" -> {
                        val page = args.filterIsInstance<Int>().first().toLong()
                        TmdbSeriesResponse(((page - 1) * 20 + 1..page * 20).map(::tmdb))
                    }
                    else -> error(method.name)
                }
            } as MovieApiService
        },
        apiKey = { key },
        language = { "en-US" },
    )

    @Test
    fun aPageShowsEveryFilmBothSourcesReturned() = runBlocking {
        val page = repository().fetchMovies(CatalogueQuery()) {}

        assertNull(page.issue)
        assertEquals(48, page.movies.count { it.tmdbId == null })
        assertEquals((1L..40L).toSet(), page.movies.mapNotNull { it.tmdbId }.toSet())
    }

    @Test
    fun theNextPageContinuesWhereTheLastOneEnded() = runBlocking {
        val series = CatalogueQuery(isSeriesMode = true)
        val shown = (1..2).flatMap { repository().fetchSeries(series.copy(currentPage = it)).movies }

        assertEquals((1L..80L).toList(), shown.mapNotNull { it.tmdbId })
    }

    @Test
    fun oneSourceIsEnough() = runBlocking {
        val withoutYts = repository(ytsWorks = false).fetchMovies(CatalogueQuery()) {}
        assertEquals(CatalogueIssue.PARTIAL_RESULTS, withoutYts.issue)
        assertEquals(40, withoutYts.movies.size)

        val withoutKey = repository(key = "").fetchMovies(CatalogueQuery()) {}
        assertEquals(CatalogueIssue.TMDB_NOT_CONFIGURED, withoutKey.issue)
        assertTrue(withoutKey.movies.all { it.tmdbId == null })
    }
}

package io.github.flavyu22.movietorrentsearchtv.data.library

import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TitleInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinueWatchingTest {
    private fun title(id: Long, series: Boolean = false) = Movie(
        id = id, title = "T$id", imdbCode = null, posterPath = null, mediumPosterPath = null,
        year = 2020, ytTrailerCode = null, genres = null, torrents = null, isSeries = series,
    )

    private fun row(id: Long, key: String, at: Long, positionMs: Long = 0L, finished: Boolean = false) =
        PlaybackProgress(id, key, "a".repeat(40), 1, "f.mkv", positionMs, 3_600_000L, finished, at)

    @Test
    fun offersUnfinishedTitlesAndNextEpisodesNewestFirst() {
        val items = ContinueWatching.items(
            history = listOf(title(1), title(2), title(3, series = true), title(4)),
            progress = listOf(
                row(1, "", at = 10, positionMs = 600_000),
                row(2, "", at = 30, finished = true),
                row(3, "s1e1", at = 5, positionMs = 600_000),
                row(3, "s1e2", at = 20, finished = true),
                row(4, "", at = 40), // The player reported nothing.
                row(9, "", at = 50, positionMs = 600_000), // Not in the history.
            ),
        )

        assertEquals(listOf(3L, 1L), items.map { it.movie.id })
        assertTrue(items.first().needsNextEpisode)
    }

    @Test
    fun onlyTheLastPlayedItemIsResumable() {
        val old = row(1, "s1e1", at = 1, positionMs = 600_000)
        assertEquals(old, ContinueWatching.resumable(listOf(old)))
        assertNull(ContinueWatching.resumable(listOf(old, row(1, "s1e2", at = 2, finished = true))))
        assertNull(ContinueWatching.resumable(emptyList()))
    }

    @Test
    fun seriesOpenOnTheSeasonBeingWatched() {
        val info = TitleInfo(seasons = mapOf(1 to 2, 2 to 5), lastAired = 2 to 5)
        assertNull(ContinueWatching.currentSeason(emptyList(), info))
        assertEquals(1, ContinueWatching.currentSeason(listOf(row(1, "s1e2", 1)), info))
        assertEquals(2, ContinueWatching.currentSeason(listOf(row(1, "s1e2", 1, finished = true)), info))
        assertEquals(1, ContinueWatching.currentSeason(listOf(row(1, "s1e2", 1, finished = true)), null))
    }

    @Test
    fun nextEpisodeCrossesSeasonsAndStopsAtTheLastBroadcast() {
        val info = TitleInfo(seasons = mapOf(1 to 2, 2 to 5), lastAired = 2 to 3)
        assertEquals(1 to 2, info.episodeAfter(1 to 1))
        assertEquals(2 to 1, info.episodeAfter(1 to 2))
        assertEquals(2 to 3, info.episodeAfter(2 to 2))
        assertNull(info.episodeAfter(2 to 3))
        assertNull(info.episodeAfter(7 to 1))
    }

    @Test
    fun readsTheEpisodeOfAKey() {
        assertEquals(2 to 14, row(1, "s2e14", 1).episode)
        assertNull(row(1, "", 1).episode)
        assertNull(row(1, "file:s2e14.mkv", 1).episode)
    }
}

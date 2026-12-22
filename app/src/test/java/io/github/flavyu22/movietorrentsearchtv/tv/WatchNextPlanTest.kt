package io.github.flavyu22.movietorrentsearchtv.tv

import io.github.flavyu22.movietorrentsearchtv.model.Movie
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchNextPlanTest {
    private fun card(id: Long, at: Long) = WatchNextCard(
        movie = Movie(
            id = id, title = "T", imdbCode = null, posterPath = null, mediumPosterPath = null,
            year = null, ytTrailerCode = null, genres = null, torrents = null,
        ),
        episode = null, isNextEpisode = false, positionMs = 1L, durationMs = 2L, watchedAt = at,
    )

    @Test
    fun updatesOnlyWhatChangedAndRemovesTheRest() {
        val plan = planWatchNext(
            cards = listOf(card(1, 10), card(2, 20), card(3, 30)),
            rows = listOf(
                WatchNextRow(100, "1", visible = true, watchedAt = 10),
                WatchNextRow(200, "2", visible = true, watchedAt = 15),
                WatchNextRow(201, "2", visible = true, watchedAt = 15),
                WatchNextRow(900, "9", visible = true, watchedAt = 5),
            ),
        )

        assertEquals(listOf(201L, 900L), plan.deletes)
        assertEquals(listOf(200L), plan.updates.map { it.first })
        assertEquals(listOf("3"), plan.inserts.map { it.id })
    }

    @Test
    fun aRemovedCardStaysAwayUntilTheTitleIsWatchedAgain() {
        val removed = WatchNextRow(100, "1", visible = false, watchedAt = 10)

        assertEquals(WatchNextPlan(emptyList(), emptyList(), emptyList()), planWatchNext(listOf(card(1, 10)), listOf(removed)))

        val again = planWatchNext(listOf(card(1, 11)), listOf(removed))
        assertEquals(listOf(100L), again.deletes)
        assertEquals(1, again.inserts.size)
    }
}

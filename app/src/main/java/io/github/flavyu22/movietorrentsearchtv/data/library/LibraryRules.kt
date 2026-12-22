package io.github.flavyu22.movietorrentsearchtv.data.library

import io.github.flavyu22.movietorrentsearchtv.model.Movie

/** How My List and the history change. Both keep the newest entry first. */
internal object LibraryRules {
    /** Puts [movie] first and drops its earlier copy, also when that came from another source. */
    fun add(current: List<Movie>, movie: Movie, maxItems: Int): List<Movie> =
        (listOf(movie) + current.filterNot { it.isSameTitleAs(movie) }).take(maxItems)

    fun toggle(current: List<Movie>, movie: Movie, maxItems: Int): List<Movie> =
        if (current.any { it.id == movie.id }) current.filterNot { it.id == movie.id }
        else add(current, movie, maxItems)

    /** Restoring a backup only adds: what is already here stays, and stays first. */
    fun merge(current: List<Movie>, restored: List<Movie>, maxItems: Int): List<Movie> {
        val merged = current.toMutableList()
        for (movie in restored) {
            if (merged.size >= maxItems) break
            if (merged.none { it.isSameTitleAs(movie) }) merged += movie
        }
        return merged
    }

    /** The restored rows that are newer than, or missing from, [current]. */
    fun newerProgress(
        current: List<PlaybackProgress>,
        restored: List<PlaybackProgress>,
    ): List<PlaybackProgress> {
        val known = current.associateBy { it.contentId to it.itemKey }
        return restored.filter { row ->
            val existing = known[row.contentId to row.itemKey]
            existing == null || row.updatedAt > existing.updatedAt
        }
    }

    private fun Movie.isSameTitleAs(other: Movie): Boolean =
        id == other.id || (isSeries == other.isSeries && title == other.title && year == other.year)
}

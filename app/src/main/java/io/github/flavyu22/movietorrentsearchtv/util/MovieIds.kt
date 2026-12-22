package io.github.flavyu22.movietorrentsearchtv.util

import io.github.flavyu22.movietorrentsearchtv.model.Movie

/**
 * The ids of catalogue titles. YTS ids are positive; TMDB numbers films and series separately,
 * so each kind gets its own negative range. Below them is [SeriesCatalogBuilder]'s range.
 */
internal object MovieIds {
    private const val TMDB_SERIES_BASE = 1_000_000_000L

    fun tmdb(tmdbId: Long, isSeries: Boolean): Long =
        if (isSeries) -(TMDB_SERIES_BASE + tmdbId) else -tmdbId

    /** Up to version 2.1.1 a series was saved under the same id as the film with its number. */
    fun current(movie: Movie): Long {
        val tmdbId = movie.tmdbId ?: return movie.id
        return if (movie.isSeries && movie.id == -tmdbId) tmdb(tmdbId, isSeries = true) else movie.id
    }
}

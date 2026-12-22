package io.github.flavyu22.movietorrentsearchtv.util

import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TmdbTitleDetails
import java.util.Locale

/**
 * Adds what the torrent indexes need (IMDb id, English title) to a TMDB catalogue entry.
 *
 * The catalogue is requested in the app language, so a non-English user only had the localized
 * title ("Parásitos") and the original one ("기생충"), while nearly every release is named
 * after the English title ("Parasite.2019").
 */
internal object TmdbTitleEnricher {
    private val IMDB_ID = Regex("tt\\d{5,12}", RegexOption.IGNORE_CASE)
    private val WORD = Regex("[\\p{L}\\p{N}]+")
    private val ENGLISH_COUNTRIES = setOf("US", "GB")
    private const val MAX_ALTERNATIVE_TITLES = 4
    private const val MAX_TITLE_CHARS = 200

    fun enrich(movie: Movie, details: TmdbTitleDetails): Movie {
        val english = (if (movie.isSeries) details.name else details.title)?.usable()
        // One-word alternatives ("HP1", working titles) are too ambiguous to match on.
        val alternatives = details.alternativeTitles
            ?.let { it.titles.orEmpty() + it.results.orEmpty() }
            .orEmpty()
            .asSequence()
            .filter { it.country?.uppercase(Locale.ROOT) in ENGLISH_COUNTRIES }
            .mapNotNull { it.title?.usable() }
            .filter { WORD.findAll(it).count() >= 2 }
            .filterNot { it.equals(english, ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(MAX_ALTERNATIVE_TITLES)
            .toList()
        return movie.copy(
            imdbCode = details.externalIds?.imdbId?.takeIf(IMDB_ID::matches) ?: movie.imdbCode,
            englishTitle = english,
            alternativeTitles = alternatives,
        )
    }

    private fun String.usable(): String? =
        trim().takeIf { it.isNotEmpty() && it.length <= MAX_TITLE_CHARS }
}

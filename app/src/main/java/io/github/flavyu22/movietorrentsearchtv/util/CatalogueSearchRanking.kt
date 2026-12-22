package io.github.flavyu22.movietorrentsearchtv.util

import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TmdbSeries
import java.text.Normalizer
import java.util.Locale
import kotlin.math.log10

/**
 * Orders catalogue results for a text query.
 *
 * With a non-English app language TMDB favours titles that literally contain the query over
 * translated ones: "spirited away" in Romanian lists a 7-vote documentary above the film
 * (19,455 votes). Votes alone would instead promote famous but loosely related titles, so
 * the title match and TMDB's own position count too.
 */
object CatalogueSearchRanking {

    /**
     * [english] is the first page of the same search in English, or empty. TMDB can push a
     * translated film pages away ("parasite" in Romanian: page 3), so its leading rows are
     * added when [results] lacks them, and its titles and positions count for the match.
     */
    fun rankTmdb(
        results: List<TmdbSeries>,
        query: String,
        english: List<TmdbSeries> = emptyList(),
    ): List<TmdbSeries> {
        val wanted = normalize(query)
        val known = results.mapTo(HashSet()) { it.id }
        val englishById = english.withIndex().associateBy { it.value.id }
        val missing = english.filter { it.id !in known }.take(MAX_ENGLISH_ADDITIONS)
        return (results + missing)
            .mapIndexed { index, item ->
                val englishMatch = englishById[item.id]
                val position = minOf(index, englishMatch?.index ?: index)
                val score = log10(1.0 + (item.voteCount ?: 0).coerceAtLeast(0)) +
                    POPULARITY_WEIGHT * log10(1.0 + (item.popularity ?: 0.0).coerceAtLeast(0.0)) +
                    titleBonus(wanted, item.name, item.originalName, englishMatch?.value?.name) -
                    POSITION_PENALTY * position
                item to score
            }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    /** YTS sends no vote count: better title matches first, its own order otherwise. */
    fun rankByTitle(results: List<Movie>, query: String): List<Movie> {
        val wanted = normalize(query)
        return results.sortedByDescending { titleBonus(wanted, it.title, it.originalTitle) }
    }

    private fun titleBonus(wanted: String, vararg titles: String?): Double {
        if (wanted.isEmpty()) return 0.0
        return titles.maxOf { raw ->
            val title = normalize(raw.orEmpty())
            when {
                title == wanted -> EXACT_BONUS
                " $title ".contains(" $wanted ") -> CONTAINS_BONUS
                else -> 0.0
            }
        }
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .lowercase(Locale.ROOT)
            .replace(APOSTROPHES, "")
            .replace(SEPARATORS, " ")
            .trim()

    private const val EXACT_BONUS = 1.75
    private const val CONTAINS_BONUS = 0.5
    private const val POPULARITY_WEIGHT = 0.5
    private const val MAX_ENGLISH_ADDITIONS = 8
    private const val POSITION_PENALTY = 0.02
    private val COMBINING_MARKS = Regex("""\p{Mn}+""")
    private val APOSTROPHES = Regex("""['’‘`]""")
    private val SEPARATORS = Regex("""[^\p{L}\p{N}]+""")
}

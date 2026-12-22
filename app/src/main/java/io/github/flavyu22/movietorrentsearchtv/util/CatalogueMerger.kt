package io.github.flavyu22.movietorrentsearchtv.util

import io.github.flavyu22.movietorrentsearchtv.model.Movie
import java.text.Normalizer
import java.util.Locale

/**
 * Joins the TMDB and YTS catalogues into one card per film.
 *
 * YTS lists "Heat" while TMDB, asked in Romanian, lists "Obsesia" with "Heat" as the original
 * title, so every title TMDB knows is compared, not only the displayed one. The year must be
 * identical: "Titanic" (1996) and "Titanic" (1997) are different films. Two TMDB entries are
 * never joined, since TMDB gives every film its own id.
 */
object CatalogueMerger {

    /** Interleaves both lists; a joined film takes the earlier of its two places. */
    fun merge(primary: List<Movie>, secondary: List<Movie>): List<Movie> {
        val ordered = buildList {
            repeat(maxOf(primary.size, secondary.size)) { index ->
                primary.getOrNull(index)?.let(::add)
                secondary.getOrNull(index)?.let(::add)
            }
        }.distinctBy(Movie::id).distinctBy { movie ->
            // YTS sometimes lists one film twice, under two ids and even two IMDb codes.
            val title = normalize(movie.title.orEmpty())
            if (movie.tmdbId != null || title.isEmpty()) movie.id else "$title:${movie.year}"
        }

        val partner = findPartners(ordered)
        val used = HashSet<Long>()
        return ordered.mapNotNull { movie ->
            if (!used.add(movie.id)) return@mapNotNull null
            val other = partner[movie.id] ?: return@mapNotNull movie
            used.add(other.id)
            joinPair(movie, other)
        }
    }

    /**
     * Adds a source that answered [late] to the cards already on screen. Those keep their
     * places and ids, so the focused card does not move under the remote; new films follow.
     */
    fun extend(shown: List<Movie>, late: List<Movie>): List<Movie> {
        val shownIds = shown.mapTo(HashSet(), Movie::id)
        val additions = late.filter { it.id !in shownIds }.distinctBy(Movie::id)
        val partner = findPartners(shown + additions)
        val enriched = shown.map { movie ->
            val other = partner[movie.id]
            if (other == null || other.id in shownIds) movie
            else joinPair(movie, other).copy(id = movie.id)
        }
        return enriched + additions.filter { partner[it.id]?.id !in shownIds }
    }

    private fun joinPair(a: Movie, b: Movie): Movie = if (a.tmdbId != null) join(a, b) else join(b, a)

    /** Maps each film found in both catalogues to its entry in the other one. */
    private fun findPartners(ordered: List<Movie>): Map<Long, Movie> {
        val tmdbByKey = HashMap<String, MutableList<Movie>>()
        ordered.filter { it.tmdbId != null }.forEach { movie ->
            keys(movie).forEach { key -> tmdbByKey.getOrPut(key) { mutableListOf() }.add(movie) }
        }
        val partner = HashMap<Long, Movie>()
        ordered.filter { it.tmdbId == null }.forEach { yts ->
            val match = keys(yts).firstNotNullOfOrNull { key ->
                tmdbByKey[key]?.firstOrNull { it.id !in partner }
            } ?: return@forEach
            partner[yts.id] = match
            partner[match.id] = yts
        }
        return partner
    }

    private fun join(tmdb: Movie, yts: Movie): Movie {
        val detailPoster = tmdb.largePosterPath ?: tmdb.mediumPosterPath ?: tmdb.posterPath
            ?: yts.largePosterPath ?: yts.mediumPosterPath ?: yts.posterPath
        // The grid keeps the medium tier: a full-size poster is wasted on a 300x450 card.
        val gridPoster = tmdb.mediumPosterPath ?: yts.mediumPosterPath ?: detailPoster
        return yts.copy(
            title = tmdb.title ?: yts.title,
            originalTitle = tmdb.originalTitle ?: yts.originalTitle,
            localizedTitle = tmdb.localizedTitle ?: yts.localizedTitle,
            // The details page skips the TMDB lookup once an IMDb id is known, so the English
            // title most releases use has to travel with the card.
            englishTitle = tmdb.englishTitle ?: yts.title,
            posterPath = gridPoster,
            mediumPosterPath = gridPoster,
            largePosterPath = detailPoster,
            genres = tmdb.genres?.takeIf { it.isNotEmpty() } ?: yts.genres,
            rating = tmdb.rating ?: yts.rating,
            tmdbId = tmdb.tmdbId,
        )
    }

    private fun keys(movie: Movie): Set<String> {
        val year = movie.year ?: return emptySet()
        return listOf(movie.title, movie.originalTitle, movie.englishTitle)
            .map { normalize(it.orEmpty()) }
            .filter { it.isNotEmpty() }
            .mapTo(LinkedHashSet()) { "$it:$year" }
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .lowercase(Locale.ROOT)
            .replace("&", " and ")
            .replace(APOSTROPHES, "")
            .replace(SEPARATORS, " ")
            .trim()

    private val COMBINING_MARKS = Regex("""\p{Mn}+""")
    private val APOSTROPHES = Regex("""['’‘`]""")
    private val SEPARATORS = Regex("""[^\p{L}\p{N}]+""")
}

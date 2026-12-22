package io.github.flavyu22.movietorrentsearchtv.util

import io.github.flavyu22.movietorrentsearchtv.model.Movie
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogueMergerTest {

    private fun tmdb(id: Long, title: String, original: String, year: Int?, english: String? = null) =
        Movie(
            id = -id, title = title, originalTitle = original, localizedTitle = title,
            englishTitle = english, imdbCode = null, posterPath = "t", mediumPosterPath = "t",
            year = year, ytTrailerCode = null, genres = listOf("Drama"), rating = 8.0,
            torrents = null, tmdbId = id,
        )

    private fun yts(id: Long, title: String, year: Int?, imdb: String = "tt$id") = Movie(
        id = id, title = title, imdbCode = imdb, posterPath = "y", mediumPosterPath = "y",
        year = year, ytTrailerCode = "code", genres = null, rating = 7.0, torrents = null,
    )

    @Test
    fun joinsByOriginalTitleAndKeepsWhatTheDetailsPageNeeds() {
        val merged = CatalogueMerger.merge(
            listOf(tmdb(949, "Obsesia", "Heat", 1995)),
            listOf(yts(1, "Heat", 1995, "tt0113277")),
        ).single()
        assertEquals("Obsesia", merged.title)
        assertEquals("Heat", merged.englishTitle)
        assertEquals("tt0113277", merged.imdbCode)
        assertEquals(949L, merged.tmdbId)
        assertEquals("t", merged.mediumPosterPath)
        assertEquals("code", merged.ytTrailerCode)
    }

    @Test
    fun joinsForeignFilmByEnglishTitle() {
        val film = tmdb(129, "Călătoria lui Chihiro", "千と千尋の神隠し", 2001, "Spirited Away")
        val merged = CatalogueMerger.merge(listOf(film), listOf(yts(2, "Spirited Away", 2001)))
        assertEquals(listOf("Călătoria lui Chihiro"), merged.map { it.title })
    }

    @Test
    fun differentFilmsWithTheSameTitleStaySeparate() {
        val merged = CatalogueMerger.merge(
            listOf(tmdb(597, "Titanic", "Titanic", 1997), tmdb(16535, "Titanic", "Titanic", 1953)),
            listOf(yts(3, "Titanic", 1996), yts(4, "Titanic", 1953)),
        )
        assertEquals(listOf(1997, 1996, 1953), merged.map { it.year })
        assertEquals(listOf(597L, null, 16535L), merged.map { it.tmdbId })

        val sameYear = CatalogueMerger.merge(
            listOf(tmdb(1, "Parasite", "Parasite", 2024), tmdb(2, "Parasite", "Parasite", 2024)),
            listOf(yts(5, "Parasite", 2024)),
        )
        assertEquals(listOf(1L, 2L), sameYear.map { it.tmdbId })
        assertEquals(listOf(5L, -2L), sameYear.map { it.id })
    }

    @Test
    fun lateSourceKeepsShownCardsInPlaceWithTheirIds() {
        val shown = listOf(tmdb(949, "Obsesia", "Heat", 1995), tmdb(2, "Alt film", "Other", 2000))
        val merged = CatalogueMerger.extend(
            shown,
            listOf(yts(20, "Nou", 2024), yts(21, "Heat", 1995, "tt0113277")),
        )
        assertEquals(listOf(-949L, -2L, 20L), merged.map { it.id })
        assertEquals("tt0113277", merged.first().imdbCode)
        assertEquals("Heat", merged.first().englishTitle)

        val reversed = CatalogueMerger.extend(
            listOf(yts(21, "Heat", 1995)), listOf(tmdb(3, "X", "X", 1990), shown.first()),
        )
        assertEquals(listOf(21L, -3L), reversed.map { it.id })
        assertEquals("Obsesia", reversed.first().title)
        assertEquals(shown, CatalogueMerger.extend(shown, emptyList()))
    }

    @Test
    fun filmListedTwiceByYtsGetsOneCard() {
        val merged = CatalogueMerger.merge(
            emptyList(),
            listOf(
                yts(10, "Dusty Slay: Wet Heat", 2025, "tt37433245"),
                yts(11, "Dusty Slay: Wet Heat", 2025, "tt37509396"),
            ),
        )
        assertEquals(listOf(10L), merged.map { it.id })
    }

    @Test
    fun numericTitlesAndUnknownYears() {
        assertEquals(
            1,
            CatalogueMerger.merge(
                listOf(yts(6, "1917", 2019)), listOf(tmdb(7, "1917: Speranță", "1917", 2019)),
            ).size,
        )
        assertEquals(
            2,
            CatalogueMerger.merge(
                listOf(yts(8, "Film", null)), listOf(tmdb(9, "Film", "Film", null)),
            ).size,
        )
    }
}

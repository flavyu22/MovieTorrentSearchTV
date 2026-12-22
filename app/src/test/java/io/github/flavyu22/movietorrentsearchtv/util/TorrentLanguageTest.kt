package io.github.flavyu22.movietorrentsearchtv.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for the torrent title release-language detection used by the language filter. */
class TorrentLanguageTest {

    @Test
    fun detectsExplicitLanguageTags() {
        assertEquals("RO", TorrentMatcher.detectTitleLanguage("Inception.2010.1080p.BluRay.DUB.RO-xGroup"))
        assertEquals("RO", TorrentMatcher.detectTitleLanguage("Film tare 2023 Romana 720p"))
        assertEquals("RO", TorrentMatcher.detectTitleLanguage("Aparitii Dublat In Romana WEB-DL"))
        assertEquals("IT", TorrentMatcher.detectTitleLanguage("Movie.2022.1080p.BluRay.ITA.ENG-xGroup"))
        assertEquals("ES", TorrentMatcher.detectTitleLanguage("Pelicula.2021.Spanish.720p.WEBRip"))
        assertEquals("ES", TorrentMatcher.detectTitleLanguage("Pelicula.Castellano.1080p"))
        assertEquals("FR", TorrentMatcher.detectTitleLanguage("Film.2020.French.BDRip"))
        assertEquals("FR", TorrentMatcher.detectTitleLanguage("Film.2020.TRUEFRENCH.1080p"))
        assertEquals("DE", TorrentMatcher.detectTitleLanguage("Movie.2019.GERMAN.1080p.BluRay"))
        assertEquals("RU", TorrentMatcher.detectTitleLanguage("Film.2018.Rus.720p"))
        assertEquals("EN", TorrentMatcher.detectTitleLanguage("Movie.2020.1080p.ENG.WEB-DL"))
    }

    @Test
    fun untaggedAndMultiLanguageReleasesHaveNoLanguage() {
        assertNull(TorrentMatcher.detectTitleLanguage("Inception.2010.1080p.BluRay.x264-GalaxyRG265"))
        assertNull(TorrentMatcher.detectTitleLanguage(null))
        assertNull(TorrentMatcher.detectTitleLanguage(""))
        assertNull(TorrentMatcher.detectTitleLanguage("Movie.2020.MULTi.1080p.BluRay"))
        assertNull(TorrentMatcher.detectTitleLanguage("Movie.2020.DUAL.AUDIO.720p"))
    }

    @Test
    fun filterKeepsUntaggedMultiAndMatchingLanguage() {
        // Untagged releases are effectively English: kept for English, hidden for others.
        assertTrue(TorrentMatcher.matchesAppLanguage("Inception.2010.1080p.BluRay.x264", "EN"))
        assertFalse(TorrentMatcher.matchesAppLanguage("Inception.2010.1080p.BluRay.x264", "RO"))
        // A MULTi that lists no languages may carry the wanted dub.
        assertTrue(TorrentMatcher.matchesAppLanguage("Movie.2020.MULTi.1080p", "ES"))
        // A MULTi that lists languages passes only when the wanted one is listed...
        assertTrue(TorrentMatcher.matchesAppLanguage("Movie.2026.1080p.ITA-ENG.MULTI.WEBRip", "IT"))
        assertFalse(TorrentMatcher.matchesAppLanguage("Movie.2026.1080p.MULTi.LAT.FRE.GER", "RO"))
        // ...except for English, where a MULTi keeps the original audio.
        assertTrue(TorrentMatcher.matchesAppLanguage("Movie.2026.1080p.MULTi.LAT.FRE.GER", "EN"))
        // Romanian subtitles count as Romanian.
        assertTrue(TorrentMatcher.matchesAppLanguage("Film.2021.1080p.WEB-DL.RoSub", "RO"))
        // Matching language passes (case-insensitive).
        assertTrue(TorrentMatcher.matchesAppLanguage("Film.2022.Romana.720p", "RO"))
        assertTrue(TorrentMatcher.matchesAppLanguage("Movie.2022.ITA.1080p", "IT"))
        // Recognizably different language is rejected.
        assertFalse(TorrentMatcher.matchesAppLanguage("Movie.2022.ITA.1080p", "RO"))
        assertFalse(TorrentMatcher.matchesAppLanguage("Film.2020.TRUEFRENCH.1080p", "EN"))
        // Blank app language disables the filter.
        assertTrue(TorrentMatcher.matchesAppLanguage("Movie.2022.ITA.1080p", ""))
    }

    @Test
    fun titleWordsBeforeTheYearAreNotLanguageTags() {
        // "It" is the film, not Italian; "El" is the film, not Greek.
        assertTrue(TorrentMatcher.matchesAppLanguage("It.2017.1080p.BluRay.x264", "EN"))
        assertTrue(TorrentMatcher.matchesAppLanguage("El Camino 2019 1080p WEBRip", "EN"))
        assertFalse(TorrentMatcher.matchesAppLanguage("It.2017.1080p.BluRay.x264", "IT"))
    }
}

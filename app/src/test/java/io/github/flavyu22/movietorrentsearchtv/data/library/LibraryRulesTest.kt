package io.github.flavyu22.movietorrentsearchtv.data.library

import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.playback.TorrentVideoFile
import io.github.flavyu22.movietorrentsearchtv.ui.components.formatPosition
import io.github.flavyu22.movietorrentsearchtv.ui.components.nextToWatch
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueSanitizer
import io.github.flavyu22.movietorrentsearchtv.util.MovieIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRulesTest {
    @Test
    fun `a film and a series with the same TMDB number have different ids`() {
        assertNotEquals(MovieIds.tmdb(1399, isSeries = false), MovieIds.tmdb(1399, isSeries = true))
    }

    @Test
    fun `a series saved by an older version gets its new id, a film keeps its own`() {
        val series = movie(-1399, "Game of Thrones", isSeries = true).copy(tmdbId = 1399)
        val film = movie(-1399, "Some Film").copy(tmdbId = 1399)
        val migrated = CatalogueSanitizer.movie(series)!!
        assertEquals(MovieIds.tmdb(1399, isSeries = true), migrated.id)
        assertEquals(migrated, CatalogueSanitizer.movie(migrated))
        assertEquals(-1399L, CatalogueSanitizer.movie(film)!!.id)
    }

    @Test
    fun `adding moves a title to the front and respects the limit`() {
        val list = listOf(movie(1, "A"), movie(2, "B"), movie(3, "C"))
        assertEquals(listOf(3L, 1L, 2L), LibraryRules.add(list, movie(3, "C"), 3).map { it.id })
        assertEquals(listOf(4L, 1L, 2L), LibraryRules.add(list, movie(4, "D"), 3).map { it.id })
    }

    @Test
    fun `a film does not replace the series with the same title and year`() {
        val list = listOf(movie(1, "Fargo", isSeries = true))
        assertEquals(2, LibraryRules.add(list, movie(2, "Fargo"), 10).size)
        assertEquals(1, LibraryRules.add(list, movie(2, "Fargo", isSeries = true), 10).size)
    }

    @Test
    fun `toggling twice leaves the list unchanged`() {
        val list = listOf(movie(1, "A"))
        val added = LibraryRules.toggle(list, movie(2, "B"), 10)
        assertEquals(listOf(2L, 1L), added.map { it.id })
        assertEquals(list, LibraryRules.toggle(added, movie(2, "B"), 10))
    }

    @Test
    fun `restoring keeps what is there and never exceeds the limit`() {
        val current = listOf(movie(1, "A"), movie(2, "B"))
        val restored = listOf(movie(2, "B"), movie(3, "C"), movie(4, "D"))
        assertEquals(listOf(1L, 2L, 3L), LibraryRules.merge(current, restored, 3).map { it.id })
    }

    @Test
    fun `restored progress wins only when it is newer`() {
        val current = listOf(progress("s1e1", updatedAt = 10), progress("s1e2", updatedAt = 10))
        val restored = listOf(
            progress("s1e1", updatedAt = 5),
            progress("s1e2", updatedAt = 20),
            progress("s1e3", updatedAt = 1),
        )
        assertEquals(
            listOf("s1e2", "s1e3"),
            LibraryRules.newerProgress(current, restored).map { it.itemKey },
        )
    }

    @Test
    fun `episodes are recognised in the file and in the torrent title`() {
        val file = TorrentVideoFile(3, "Show/Show.S02E05.1080p.mkv", 1)
        assertEquals("s2e5", PlaybackProgress.itemKey(file, isSeries = true))
        assertEquals("s2e5", PlaybackProgress.itemKey("Show S02E05 720p WEB", isSeries = true))
        assertNull(PlaybackProgress.itemKey("Show S02 Complete", isSeries = true))
        assertEquals("", PlaybackProgress.itemKey("Film 2024 1080p", isSeries = false))
        assertEquals("", PlaybackProgress.itemKey(TorrentVideoFile(1, "Film.mkv", 1), isSeries = false))
        assertEquals(
            "file:pilot.mkv",
            PlaybackProgress.itemKey(TorrentVideoFile(1, "Show/Pilot.mkv", 1), isSeries = true),
        )
    }

    @Test
    fun `only a started and unfinished video can be continued`() {
        assertNull(progress(positionMs = 59_000).resumePositionMs)
        assertEquals(60_000L, progress(positionMs = 60_000).resumePositionMs)
        assertNull(progress(positionMs = 60_000, finished = true).resumePositionMs)
        assertTrue(PlaybackProgress.isFinished(95, 100))
        assertFalse(PlaybackProgress.isFinished(94, 100))
        assertFalse(PlaybackProgress.isFinished(94, 0))
    }

    @Test
    fun `the list opens on the episode to watch next`() {
        assertEquals(0, nextToWatch(listOf(null, null)))
        val seen = progress(updatedAt = 1, finished = true)
        assertEquals(1, nextToWatch(listOf(seen, progress(updatedAt = 2), null)))
        assertEquals(2, nextToWatch(listOf(seen, progress(updatedAt = 2, finished = true), null)))
        assertEquals(1, nextToWatch(listOf(null, seen)))
    }

    @Test
    fun `positions read like a player clock`() {
        assertEquals("1:05", formatPosition(65_400))
        assertEquals("1:02:03", formatPosition(3_723_000))
    }
}

internal fun movie(id: Long, title: String, isSeries: Boolean = false) = Movie(
    id = id,
    title = title,
    imdbCode = null,
    posterPath = null,
    mediumPosterPath = null,
    year = 2014,
    ytTrailerCode = null,
    genres = null,
    torrents = null,
    isSeries = isSeries,
)

internal fun progress(
    itemKey: String = "",
    positionMs: Long = 0,
    finished: Boolean = false,
    updatedAt: Long = 0,
) = PlaybackProgress(
    contentId = 7,
    itemKey = itemKey,
    infoHash = "a".repeat(40),
    fileId = 1,
    fileName = "video.mkv",
    positionMs = positionMs,
    durationMs = 100_000,
    finished = finished,
    updatedAt = updatedAt,
)

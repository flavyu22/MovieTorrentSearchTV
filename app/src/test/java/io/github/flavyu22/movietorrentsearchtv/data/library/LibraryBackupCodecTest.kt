package io.github.flavyu22.movietorrentsearchtv.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBackupCodecTest {
    private val snapshot = LibrarySnapshot(
        myList = listOf(movie(1, "Ștefan „cel Mare”"), movie(-2, "Show", isSeries = true)),
        history = listOf(movie(3, "Film")),
        progress = listOf(progress("s1e2", positionMs = 61_000, updatedAt = 50)),
        searches = listOf("dune"),
    )

    @Test
    fun `a backup reads back as it was written`() {
        assertEquals(snapshot, LibraryBackupCodec.decode(LibraryBackupCodec.encode(snapshot, 100), 100))
    }

    @Test
    fun `other files and newer versions are refused`() {
        val valid = LibraryBackupCodec.encode(snapshot, 100)
        listOf(
            "",
            "not json",
            "[]",
            "{}",
            valid.dropLast(20),
            valid.replace("\"version\":1", "\"version\":2"),
            valid.replace("movietorrentsearchtv-backup", "something-else"),
        ).forEach { assertNull(it.take(40), LibraryBackupCodec.decode(it, 100)) }
    }

    @Test
    fun `damaged rows are dropped and values are bounded`() {
        val json = """{"format":"movietorrentsearchtv-backup","version":1,
            "my_list":[null,{"id":0,"title":"No id"},{"id":5},
              {"id":6,"title":"Good","small_cover_image":"http://evil.example/x.png"}],
            "searches":[null,"ok"],
            "progress":[null,{"content_id":1},{"content_id":1,"item":"","info_hash":"zz"},
              {"content_id":1,"item":"","info_hash":"${"A".repeat(40)}","position_ms":900,
               "duration_ms":500,"updated_at":999999}]}"""
        val decoded = LibraryBackupCodec.decode(json, nowMs = 1_000)!!
        assertEquals(listOf(6L), decoded.myList.map { it.id })
        assertNull(decoded.myList.single().posterPath)
        assertTrue(decoded.history.isEmpty())
        assertEquals(listOf("ok"), decoded.searches)
        val row = decoded.progress.single()
        assertEquals("a".repeat(40), row.infoHash)
        assertEquals(500L, row.positionMs)
        assertEquals(1_000L, row.updatedAt)
    }
}

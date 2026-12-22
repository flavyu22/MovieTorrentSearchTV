package io.github.flavyu22.movietorrentsearchtv.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerProtocolTest {
    private fun parse(vararg extras: Pair<String, Any?>) =
        PlayerProtocol.parseReport(extras.toMap()::get)

    @Test
    fun `MX style results use Ints`() =
        assertEquals(PlayerReport(90_000, 600_000), parse("position" to 90_000, "duration" to 600_000, "end_by" to "user"))

    @Test
    fun `VLC results use Longs under other names`() =
        assertEquals(PlayerReport(90_000, 600_000), parse("extra_position" to 90_000L, "extra_duration" to 600_000L))

    @Test
    fun `reaching the end has no position`() =
        assertEquals(PlayerReport(null, 0), parse("end_by" to "playback_completion"))

    @Test
    fun `nothing usable leaves the saved progress alone`() {
        assertNull(parse())
        assertNull(parse("position" to 0, "duration" to 0))
        assertNull(parse("position" to "90000"))
        assertNull(parse("extra_position" to -1L))
    }
}

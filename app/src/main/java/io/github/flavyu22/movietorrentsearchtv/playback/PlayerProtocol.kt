package io.github.flavyu22.movietorrentsearchtv.playback

import android.content.Intent

/** What a player reported when it closed. [positionMs] is null when the video ended. */
data class PlayerReport(val positionMs: Long?, val durationMs: Long)

/**
 * The start position and the result of external players. MX Player defined the common form
 * (`position` as an Int); Just Player, mpv and others follow it. VLC uses Longs and its own names.
 */
internal object PlayerProtocol {
    private const val VLC_PACKAGE = "org.videolan.vlc"
    private const val ENDED_BY_COMPLETION = "playback_completion"
    private val POSITION_KEYS = listOf("extra_position", "position")
    private val DURATION_KEYS = listOf("extra_duration", "duration")

    fun putStart(intent: Intent, playerPackage: String?, startMs: Long) {
        intent.putExtra("from_start", startMs <= 0L)
        intent.putExtra("return_result", true)
        if (playerPackage == VLC_PACKAGE) {
            intent.putExtra("position", startMs)
        } else {
            intent.putExtra("position", startMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
        }
    }

    /** Null when the player said nothing usable; the saved progress must then stay as it is. */
    fun parseReport(extra: (String) -> Any?): PlayerReport? {
        val durationMs = DURATION_KEYS.firstNotNullOfOrNull { number(extra(it)) }
            ?.coerceAtLeast(0L) ?: 0L
        if (extra("end_by") == ENDED_BY_COMPLETION) return PlayerReport(null, durationMs)
        val positionMs = POSITION_KEYS.firstNotNullOfOrNull { number(extra(it)) } ?: return null
        // Zero is also what players send when the video never opened.
        return if (positionMs > 0L) PlayerReport(positionMs, durationMs) else null
    }

    private fun number(value: Any?): Long? = (value as? Number)?.toLong()
}

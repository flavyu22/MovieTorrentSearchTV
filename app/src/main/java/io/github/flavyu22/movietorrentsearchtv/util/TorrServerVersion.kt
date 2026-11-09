package io.github.flavyu22.movietorrentsearchtv.util

/**
 * Pure parser/comparator for TorrServer "MatriX" version strings. Both sides of the update
 * notice produce this shape: the server's `/echo` probe answers e.g. `MatriX.150` and the
 * upstream release feed tags releases the same way (`MatriX.150`, occasionally with a patch
 * component like `MatriX.142.2`). Anything else parses to null so the notice stays silent
 * instead of guessing an ordering.
 */
object TorrServerVersion {
    private val TAG = Regex("(?i)^(?:matrix\\.)?(\\d+(?:\\.\\d+){0,2})$")
    private const val MAX_LENGTH = 32
    private const val MAX_COMPONENT_VALUE = 999_999

    /** Returns 1–3 numeric components, missing trailing components comparing as zero. */
    fun parse(raw: String?): List<Int>? {
        val trimmed = raw?.trim() ?: return null
        if (trimmed.isEmpty() || trimmed.length > MAX_LENGTH) return null
        val match = TAG.matchEntire(trimmed) ?: return null
        val components = match.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
        if (components.any { it !in 0..MAX_COMPONENT_VALUE }) return null
        return components
    }

    /** Negative when [server] predates [latest], zero when equal, positive when newer; null when unparseable. */
    fun compare(server: String?, latest: String?): Int? {
        val left = parse(server) ?: return null
        val right = parse(latest) ?: return null
        val size = maxOf(left.size, right.size)
        for (index in 0 until size) {
            val l = left.getOrElse(index) { 0 }
            val r = right.getOrElse(index) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }
}
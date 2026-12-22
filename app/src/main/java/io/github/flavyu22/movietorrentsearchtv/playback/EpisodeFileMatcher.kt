package io.github.flavyu22.movietorrentsearchtv.playback

/** Reads the season and episode out of release titles and of file names inside a torrent. */
internal object EpisodeFileMatcher {
    private val SEASON_EPISODE =
        Regex("""(?i)(?<![a-z0-9])S(\d{1,2})[ ._-]*E(\d{1,3})(?!\d)""")

    // The codec exclusion keeps "DDP5.1 x264" from reading as season 1, episode 264.
    private val CROSS = Regex("""(?i)(?<![a-z0-9])(\d{1,2})x(?!26[3-6](?!\d))(\d{2,3})(?!\d)""")

    // "S01E01-E10", "S01E01-10", "S01E01E02"; not "S01E01-720p".
    private val RANGE_TAIL = Regex("""(?i)^[ ._]*(?:[-–~][ ._]*E?|E)\d{1,3}(?![\dpi])""")

    fun parse(name: String): Pair<Int, Int>? = find(name)?.toEpisode()

    /** The one episode a release title asks for; null when it names a range or none at all. */
    fun parseSingle(title: String): Pair<Int, Int>? {
        val match = find(title) ?: return null
        if (RANGE_TAIL.containsMatchIn(title.substring(match.range.last + 1))) return null
        return match.toEpisode()
    }

    private fun find(name: String) = SEASON_EPISODE.find(name) ?: CROSS.find(name)

    private fun MatchResult.toEpisode() = groupValues[1].toInt() to groupValues[2].toInt()
}

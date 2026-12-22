package io.github.flavyu22.movietorrentsearchtv.playback

/** A playable file inside a torrent. [path] is relative to the torrent, [name] is its last part. */
data class TorrentVideoFile(val id: Int, val path: String, val size: Long) {
    val name: String = path.substringAfterLast('/').substringAfterLast('\\')

    /** Season and episode read from the file name, when it has them. */
    val episode: Pair<Int, Int>? = EpisodeFileMatcher.parse(name)
}

internal sealed interface FileSelection {
    data class Play(val file: TorrentVideoFile) : FileSelection
    data class Choose(val files: List<TorrentVideoFile>) : FileSelection
    data object None : FileSelection
}

/** Decides which file of a torrent to play, or that only the user can tell. */
internal object TorrentFileSelector {
    private const val MIN_FEATURE_BYTES = 50L * 1024L * 1024L

    // Above this size the bitrate usually exceeds what an ordinary swarm can sustain.
    private const val MAX_STREAMABLE_BYTES = 25L * 1024L * 1024L * 1024L

    private val SAMPLE = Regex("""(?i)(?<![a-z0-9])sample(?![a-z0-9])""")
    private val NUMBER = Regex("""\d+""")

    /**
     * The episode named by [title] wins. Otherwise a pack of episodes is never guessed: the
     * largest file of a season is just its longest episode.
     */
    fun select(files: List<TorrentVideoFile>, title: String, isSeries: Boolean): FileSelection {
        val videos = files.filterNot { SAMPLE.containsMatchIn(it.path) }.ifEmpty { files }
        if (videos.isEmpty()) return FileSelection.None

        EpisodeFileMatcher.parseSingle(title)?.let { wanted ->
            val matches = videos.filter { it.episode == wanted }
            if (matches.isNotEmpty()) return FileSelection.Play(mostStreamable(matches))
        }
        val episodeCount = videos.mapNotNull { it.episode }.distinct().size
        if (videos.size > 1 && (isSeries || episodeCount > 1)) {
            return FileSelection.Choose(videos.sortedWith(PLAY_ORDER))
        }
        val features = videos.filter { it.size > MIN_FEATURE_BYTES }.ifEmpty { videos }
        return FileSelection.Play(mostStreamable(features))
    }

    /**
     * The largest file an ordinary swarm can keep up with; when all of them are heavier, the
     * smallest one, which has the lowest bitrate.
     */
    private fun mostStreamable(files: List<TorrentVideoFile>): TorrentVideoFile =
        files.filter { it.size <= MAX_STREAMABLE_BYTES }.maxByOrNull { it.size }
            ?: files.minBy { it.size }

    /** Known episodes in order, then the other files by name with "2" before "10". */
    private val PLAY_ORDER = compareBy<TorrentVideoFile>(
        { it.episode?.first ?: Int.MAX_VALUE },
        { it.episode?.second ?: Int.MAX_VALUE },
        { file -> NUMBER.replace(file.path.lowercase()) { it.value.padStart(12, '0') } },
    )
}

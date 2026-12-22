package io.github.flavyu22.movietorrentsearchtv.model

import com.google.gson.annotations.SerializedName

/** What the details page adds to a catalogue entry. */
data class TitleInfo(
    val overview: String? = null,
    val runtimeMinutes: Int? = null,
    /** Episode count of every numbered season. */
    val seasons: Map<Int, Int> = emptyMap(),
    /** The newest episode already broadcast, as (season, episode). */
    val lastAired: Pair<Int, Int>? = null,
) {
    /** The episode after [current]; null when there is none yet, or it is not known. */
    fun episodeAfter(current: Pair<Int, Int>): Pair<Int, Int>? {
        val (season, episode) = current
        val count = seasons[season] ?: return null
        val next = when {
            episode < count -> season to episode + 1
            (seasons[season + 1] ?: 0) > 0 -> season + 1 to 1
            else -> return null
        }
        val aired = lastAired ?: return next
        return next.takeIf { it.first < aired.first || (it.first == aired.first && it.second <= aired.second) }
    }
}

/** Films answer with `runtime`, series with `seasons` and `last_episode_to_air`. */
data class TmdbInfoResponse(
    val overview: String? = null,
    val runtime: Int? = null,
    val seasons: List<TmdbSeasonSummary?>? = null,
    @SerializedName("last_episode_to_air") val lastEpisode: TmdbEpisode? = null,
)

data class TmdbSeasonSummary(
    @SerializedName("season_number") val number: Int? = null,
    @SerializedName("episode_count") val episodeCount: Int? = null,
)

data class TmdbSeasonResponse(val episodes: List<TmdbEpisode?>? = null)

data class TmdbEpisode(
    @SerializedName("season_number") val season: Int? = null,
    @SerializedName("episode_number") val number: Int? = null,
    val name: String? = null,
)

data class TmdbFindResponse(
    @SerializedName("movie_results") val movies: List<TmdbFoundTitle?>? = null,
    @SerializedName("tv_results") val series: List<TmdbFoundTitle?>? = null,
)

data class TmdbFoundTitle(val id: Long? = null)

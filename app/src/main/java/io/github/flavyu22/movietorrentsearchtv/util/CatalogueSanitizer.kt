package io.github.flavyu22.movietorrentsearchtv.util

import io.github.flavyu22.movietorrentsearchtv.config.RemoteHosts
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.Torrent
import java.util.Calendar
import java.util.Locale

/** Bounds and validates titles that come from the network, from storage or from a backup file. */
internal object CatalogueSanitizer {
    const val MAX_TITLE_CHARS = 300
    private const val MAX_GENRE_CHARS = 60
    private const val MAX_GENRES_PER_MOVIE = 20
    private const val MAX_TORRENTS_PER_MOVIE = 24
    private const val MAX_TORRENT_LABEL_CHARS = 80
    private const val MAX_SWARM_COUNT = 100_000_000
    private const val MIN_CATALOGUE_YEAR = 1870
    private val IMDB_CODE = Regex("tt\\d{5,12}", RegexOption.IGNORE_CASE)
    private val INFO_HASH = Regex("(?:[a-f0-9]{40}|[a-z2-7]{32})", RegexOption.IGNORE_CASE)
    private const val MAX_ALTERNATIVE_TITLES = 50

    fun movie(
        movie: Movie?,
        requirePositiveId: Boolean = false,
    ): Movie? {
        movie ?: return null
        if (movie.id == 0L || (requirePositiveId && movie.id < 1L)) return null
        val title = text(movie.title, MAX_TITLE_CHARS) ?: return null
        val tmdbId = movie.tmdbId?.takeIf { it > 0L }
        val torrents = movie.torrents.orEmpty()
            .asSequence()
            .take(MAX_TORRENTS_PER_MOVIE)
            .mapNotNull(::torrent)
            .toList()
            .takeIf { it.isNotEmpty() }

        return movie.copy(
            id = MovieIds.current(movie),
            title = title,
            originalTitle = text(movie.originalTitle, MAX_TITLE_CHARS),
            localizedTitle = text(movie.localizedTitle, MAX_TITLE_CHARS),
            englishTitle = text(movie.englishTitle, MAX_TITLE_CHARS),
            alternativeTitles = movie.alternativeTitles.orEmpty()
                .asSequence()
                .take(MAX_ALTERNATIVE_TITLES)
                .mapNotNull { text(it, MAX_TITLE_CHARS) }
                .toList()
                .takeIf { it.isNotEmpty() },
            imdbCode = movie.imdbCode
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf(IMDB_CODE::matches),
            posterPath = RemoteUrlPolicy.allowlistedHttps(
                movie.posterPath,
                RemoteHosts.catalogueImageHostSuffixes,
            ),
            mediumPosterPath = RemoteUrlPolicy.allowlistedHttps(
                movie.mediumPosterPath,
                RemoteHosts.catalogueImageHostSuffixes,
            ),
            largePosterPath = RemoteUrlPolicy.allowlistedHttps(
                movie.largePosterPath,
                RemoteHosts.catalogueImageHostSuffixes,
            ),
            year = movie.year?.takeIf { it in MIN_CATALOGUE_YEAR..currentYear() + 2 },
            ytTrailerCode = RemoteUrlPolicy.youtubeVideoId(movie.ytTrailerCode),
            genres = movie.genres.orEmpty()
                .asSequence()
                .mapNotNull { text(it, MAX_GENRE_CHARS) }
                .distinct()
                .take(MAX_GENRES_PER_MOVIE)
                .toList()
                .takeIf { it.isNotEmpty() },
            rating = movie.rating?.takeIf { it.isFinite() }?.coerceIn(0.0, 10.0),
            torrents = torrents,
            tmdbId = tmdbId,
            url = RemoteUrlPolicy.allowlistedHttps(movie.url, RemoteHosts.ytsHostSuffixes),
        )
    }

    private fun torrent(torrent: Torrent?): Torrent? {
        torrent ?: return null
        val hash = torrent.hash
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf(INFO_HASH::matches)
            ?: return null
        return torrent.copy(
            url = null,
            hash = hash,
            quality = text(torrent.quality, MAX_TORRENT_LABEL_CHARS),
            type = text(torrent.type, MAX_TORRENT_LABEL_CHARS),
            size = text(torrent.size, MAX_TORRENT_LABEL_CHARS),
            seeds = torrent.seeds?.coerceIn(0, MAX_SWARM_COUNT),
            peers = torrent.peers?.coerceIn(0, MAX_SWARM_COUNT),
            seasonEpisode = text(torrent.seasonEpisode, MAX_TORRENT_LABEL_CHARS),
        )
    }

    fun text(value: String?, maxLength: Int): String? = value
        ?.asSequence()
        ?.filterNot(Char::isISOControl)
        ?.joinToString("")
        ?.trim()
        ?.take(maxLength)
        ?.takeIf(String::isNotBlank)

    private fun currentYear(): Int = Calendar.getInstance().get(Calendar.YEAR)
}

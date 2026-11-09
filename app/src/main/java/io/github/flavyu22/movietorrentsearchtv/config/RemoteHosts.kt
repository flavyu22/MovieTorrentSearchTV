package io.github.flavyu22.movietorrentsearchtv.config

/** One Kotlin source of truth for public service endpoints and host allow-lists. */
object RemoteHosts {
    const val YTS_API_BASE_URL = "https://yts.gg/api/v2/"
    const val TMDB_API_BASE_URL = "https://api.themoviedb.org/3/"

    /** Secondary multilingual metadata source; keyless public API. */
    const val WIKIDATA_API_URL = "https://www.wikidata.org/w/api.php"
    const val TMDB_POSTER_BASE_URL = "https://image.tmdb.org/t/p/w500/"

    /**
     * Poster tier served to the catalogue grid.
     *
     * Grid cards decode artwork into a fixed 300x450 box (220x330 on low-RAM devices), so the
     * w500 tier the grid used to request carried ~2.2x the bytes and ~2.2x the JPEG
     * entropy-decoding work for pixels the card immediately throws away. w342 (342x513) still
     * covers the decode box, and bytes over the wire are the dominant cost of populating a grid
     * page on a TV. [TMDB_POSTER_BASE_URL] (w500) stays reserved for the details pane, which
     * decodes up to `MAX_POSTER_DECODE_PX`.
     */
    const val TMDB_POSTER_GRID_BASE_URL = "https://image.tmdb.org/t/p/w342/"
    const val PIRATE_BAY_SITE_URL = "https://thepiratebay.org"
    const val PIRATE_BAY_API_URL = "https://apibay.org"

    /**
     * Canonical upstream release feed for the informational TorrServer update notice.
     * Never drives a download or install — the JSON only names the newest upstream tag
     * (see [io.github.flavyu22.movietorrentsearchtv.security.TorrserverReleaseUrlPolicy]).
     */
    const val TORRSERVER_RELEASES_API_URL =
        "https://api.github.com/repos/YouROK/TorrServer/releases/latest"
    const val EZTV_SITE_URL = "https://eztvx.to"
    const val EZTV_API_URL = "$EZTV_SITE_URL/api/get-torrents"

    val ytsMirrorBaseUrls: List<String> = listOf(
        // Verified live 2026-08 (each answers /api/v2/list_movies.json with status=ok).
        // Removed as dead: yts.mx / ytx.bz (NXDOMAIN), yts.pm (404), yts.lu and
        // www12.yts-official.to (serve an HTML shell instead of the JSON API).
        "https://yts.gg",
        "https://yts.lt",
        "https://movies-api.accel.li",
        "https://yts.bz",
        "https://yts.ag",
    )

    val ytsHostSuffixes: Set<String> = setOf(
        "yts.gg", "yts.bz", "yts.lt", "yts.ag", "accel.li",
    )

    val eztvLinkHostSuffixes: Set<String> = setOf("eztvx.to", "eztv.re", "zoink.ch")

    val catalogueImageHostSuffixes: Set<String> = ytsHostSuffixes + setOf(
        "image.tmdb.org",
        // EZTV serves episode screenshots from these hosts.
        "ezimg.ch", "eztv.re", "eztvx.to", "zoink.ch",
        "solidtorrents.eu",
    )
}

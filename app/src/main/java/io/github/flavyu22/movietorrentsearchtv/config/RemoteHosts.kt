package io.github.flavyu22.movietorrentsearchtv.config

/** One Kotlin source of truth for public service endpoints and host allow-lists. */
object RemoteHosts {
    // The YTS API itself announces this as its new base URL (2026-11); the yts.* mirrors below
    // now only 301-redirect to yts.pw.
    const val YTS_API_BASE_URL = "https://movies-api.accel.li/api/v2/"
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

    /** Keyless JSON listing (`/get-posts/…:format:json/`), verified live 2026-11-26. */
    const val THERARBG_SITE_URL = "https://therarbg.to"
    const val EZTV_API_URL = "$EZTV_SITE_URL/api/get-torrents"

    val ytsMirrorBaseUrls: List<String> = listOf(
        // Verified live 2026-08 (each answers /api/v2/list_movies.json with status=ok).
        // Removed as dead: yts.mx / ytx.bz (NXDOMAIN), yts.pm (404), yts.lu and
        // www12.yts-official.to (serve an HTML shell instead of the JSON API).
        // Re-verified 2026-11-18: only movies-api.accel.li and yts.pw answer with JSON;
        // yts.gg / yts.lt / yts.bz / yts.ag 301-redirect to yts.pw and stay as fallbacks.
        "https://movies-api.accel.li",
        "https://yts.pw",
        "https://yts.gg",
        "https://yts.lt",
        "https://yts.bz",
        "https://yts.ag",
    )

    val ytsHostSuffixes: Set<String> = setOf(
        // yts.pw also covers img.yts.pw, where the current API serves every cover image.
        "yts.gg", "yts.bz", "yts.lt", "yts.ag", "accel.li", "yts.pw",
    )

    val eztvLinkHostSuffixes: Set<String> = setOf("eztvx.to", "eztv.re", "zoink.ch")

    val catalogueImageHostSuffixes: Set<String> = ytsHostSuffixes + setOf(
        "image.tmdb.org",
        // EZTV serves episode screenshots from these hosts.
        "ezimg.ch", "eztv.re", "eztvx.to", "zoink.ch",
        "solidtorrents.eu",
    )
}

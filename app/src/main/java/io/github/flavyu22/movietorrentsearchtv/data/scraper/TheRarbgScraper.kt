package io.github.flavyu22.movietorrentsearchtv.data.scraper

import io.github.flavyu22.movietorrentsearchtv.config.RemoteHosts
import io.github.flavyu22.movietorrentsearchtv.model.TorrentSource
import io.github.flavyu22.movietorrentsearchtv.model.UnifiedTorrent
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale

/**
 * TheRARBG (therarbg.to) — a keyless index of scene and P2P releases that carries a large
 * share of releases the other providers do not: for "Iron Man 2008" 34 of its 50 hashes were
 * absent from TPB (verified live 2026-11-26).
 *
 * The listing page has a JSON rendition selected by a `format:json` path segment:
 *
 *   GET /get-posts/keywords:{query}[:category:Movies|TV]:format:json/
 *     → { "count", "total", "results": [ { "pk", "n" (name), "a" (unix seconds),
 *          "c" (category), "s" (bytes), "se" (seeders), "le" (leechers),
 *          "i" (imdb id), "h" (info hash, upper-case hex) } ] }
 *
 * Path segments are separated by `:`, so a colon inside the query (e.g. "Dune: Part Two")
 * starts a new filter and silently changes the search; colons and slashes are therefore
 * replaced with spaces before encoding. An IMDb id passed as a keyword matches the
 * release's `i` field exactly, so this index also serves the IMDb flow. (`imdb:` exists as
 * a filter but is ignored by the server and returns the unfiltered catalogue, XXX included,
 * so it is deliberately not used.) Rows outside the video categories are always dropped.
 */
class TheRarbgScraper(private val client: OkHttpClient) : TorrentScraper {
    override val source = TorrentSource(
        name = SOURCE_NAME,
        url = RemoteHosts.THERARBG_SITE_URL,
        reliability = 0.9f,
        supportedCategories = listOf(TorrentSource.Category.MOVIES, TorrentSource.Category.TV_SHOWS),
    )

    override suspend fun search(
        query: String,
        category: TorrentSource.Category,
    ): List<UnifiedTorrent> {
        val cleaned = sanitizeQuery(query)
        if (cleaned.isBlank()) return emptyList()
        return fetch(buildSearchUrl(cleaned, category))
    }

    override suspend fun searchByImdb(imdbId: String): List<UnifiedTorrent> {
        val digits = imdbId.trim().removePrefix("tt").removePrefix("TT")
        require(digits.length in 5..12 && digits.all(Char::isDigit)) { "Invalid IMDb id" }
        return fetch(buildSearchUrl("tt$digits", TorrentSource.Category.ALL))
    }

    internal fun buildSearchUrl(query: String, category: TorrentSource.Category): String {
        val keywords = URLEncoder.encode(query, Charsets.UTF_8.name()).replace("+", "%20")
        val categoryFilter = when (category) {
            TorrentSource.Category.MOVIES -> ":category:Movies"
            TorrentSource.Category.TV_SHOWS -> ":category:TV"
            else -> ""
        }
        return "${RemoteHosts.THERARBG_SITE_URL}/get-posts/keywords:$keywords$categoryFilter:format:json/"
    }

    private suspend fun fetch(url: String): List<UnifiedTorrent> {
        val request = Request.Builder().url(url).get().build()
        val body = try {
            client.awaitBody(request, maxBytes = MAX_SCRAPER_JSON_BYTES)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw IOException("${source.name}: ${failure.userMessage()}", failure)
        }
        return try {
            parseResponse(body)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw IOException("${source.name}: invalid response", failure)
        }
    }

    internal fun parseResponse(body: String): List<UnifiedTorrent> {
        val root = JSONObject(body)
        val rows = root.optJSONArray("results")
            ?: throw IOException("TheRARBG response is missing results")
        val count = minOf(rows.length(), MAX_SCRAPER_RESULTS)
        val results = ArrayList<UnifiedTorrent>(count)

        for (index in 0 until count) {
            val item = rows.optJSONObject(index) ?: continue
            if (item.optString("c") !in VIDEO_CATEGORIES) continue
            val title = item.optString("n").trim().take(MAX_TORRENT_TITLE_CHARS)
            if (title.isEmpty()) continue
            val infoHash = item.optString("h").trim().lowercase(Locale.ROOT).take(64)
            if (!INFO_HASH.matches(infoHash)) continue

            val sizeBytes = item.optLong("s", 0L).coerceAtLeast(0L)
            val added = item.optLong("a", 0L).takeIf { it > 0L }?.toString()
            val seasonEpisode = extractSeasonEpisode(title)
            // The detail page is only ever a same-host HTTPS link built from the opaque
            // post key; nothing from the payload is used verbatim as a URL.
            val postKey = item.optString("pk").trim()
            // The site answers 404 for `/post-detail/{pk}/` alone and needs a slug segment
            // after the key (any slug is accepted), so one is derived from the title.
            val detailLink = postKey
                .takeIf { POST_KEY.matches(it) }
                ?.let { "${RemoteHosts.THERARBG_SITE_URL}/post-detail/$it/${slugOf(title)}/" }

            results += UnifiedTorrent(
                infoHash = infoHash,
                title = title,
                magnetUrl = enhanceMagnet("magnet:?xt=urn:btih:$infoHash&dn=${encodeMagnetName(title)}"),
                size = normalizeSize(sizeBytes.toString()),
                seeds = item.optInt("se", 0).coerceAtLeast(0),
                peers = item.optInt("le", 0).coerceAtLeast(0),
                quality = extractQuality(title),
                source = source.name,
                language = detectLanguage(title, source.name),
                uploadDate = added,
                seasonEpisode = seasonEpisode,
                originalLink = detailLink,
                isSeries = seasonEpisode != null || item.optString("c") == "TV",
            )
        }
        return results
    }

    /** Lower-case ASCII slug of [title] for the detail URL; never empty. */
    private fun slugOf(title: String): String = title
        .lowercase(Locale.ROOT)
        .replace(NON_SLUG, "-")
        .trim('-')
        .take(MAX_SLUG_CHARS)
        .trimEnd('-')
        .ifEmpty { "torrent" }

    /** Collapses whitespace and removes the characters the path syntax treats as separators. */
    private fun sanitizeQuery(raw: String): String = raw
        .replace(PATH_SEPARATORS, " ")
        .replace(WHITESPACE, " ")
        .trim()

    private fun Exception.userMessage(): String = when (this) {
        is java.net.SocketTimeoutException -> "timed out"
        is java.net.UnknownHostException -> "host unreachable"
        is javax.net.ssl.SSLException -> "secure connection failed"
        is HttpStatusException -> "HTTP $statusCode"
        is IOException -> message ?: "network error"
        else -> "network error"
    }

    internal companion object {
        const val SOURCE_NAME = "TheRARBG"
        val VIDEO_CATEGORIES = setOf("Movies", "TV", "Anime")
        val INFO_HASH = Regex("[a-f0-9]{40}")
        val POST_KEY = Regex("[a-z0-9]{3,16}")
        val PATH_SEPARATORS = Regex("[:/\\\\]")
        val NON_SLUG = Regex("[^a-z0-9]+")
        const val MAX_SLUG_CHARS = 80
        val WHITESPACE = Regex("\\s+")
    }
}

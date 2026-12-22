package io.github.flavyu22.movietorrentsearchtv.data.scraper

import io.github.flavyu22.movietorrentsearchtv.model.TorrentSource
import io.github.flavyu22.movietorrentsearchtv.config.RemoteHosts
import io.github.flavyu22.movietorrentsearchtv.model.UnifiedTorrent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/** EZTV's official API supports exact series lookup by IMDb id. */
class EztvScraper(private val client: OkHttpClient) : TorrentScraper {
    override val source = TorrentSource(
        name = "EZTV",
        url = RemoteHosts.EZTV_SITE_URL,
        reliability = 0.95f,
        supportedCategories = listOf(TorrentSource.Category.TV_SHOWS)
    )

    override suspend fun search(
        query: String,
        category: TorrentSource.Category
    ): List<UnifiedTorrent> {
        if (category !in setOf(TorrentSource.Category.TV_SHOWS, TorrentSource.Category.ALL)) {
            return emptyList()
        }
        // The official endpoint has no title-search parameter. Do not request the
        // global latest feed and pretend it is a result for the user's query.
        val imdbId = IMDB_IN_QUERY.find(query)?.value ?: return emptyList()
        return searchByImdb(imdbId)
    }

    override suspend fun searchByImdb(imdbId: String): List<UnifiedTorrent> {
        val digits = imdbId.trim().removePrefix("tt")
        require(digits.isNotEmpty() && digits.all(Char::isDigit)) { "Invalid IMDb id" }
        val firstBody = fetchPage(digits, page = 1)
        val firstPage = parseEztvResponse(firstBody)
        val pageCount = pageCount(JSONObject(firstBody).optInt("torrents_count", 0))
        if (pageCount <= 1) return firstPage

        // Pages are newest-first, so reading only the first one hid every older season of a
        // long show. The extra pages are best-effort: one that fails, or misses the budget
        // (kept below the aggregator's per-source timeout), never discards the others.
        val pages = arrayOfNulls<List<UnifiedTorrent>>(pageCount)
        pages[0] = firstPage
        val permits = Semaphore(PARALLEL_PAGES)
        withTimeoutOrNull(EXTRA_PAGES_TIMEOUT_MS) {
            coroutineScope {
                for (page in 2..pageCount) launch {
                    permits.withPermit {
                        try {
                            pages[page - 1] = parseEztvResponse(fetchPage(digits, page))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // Best-effort page.
                        }
                    }
                }
            }
        }
        return pages.filterNotNull().flatten().distinctBy(UnifiedTorrent::infoHash)
    }

    private suspend fun fetchPage(digits: String, page: Int): String = client.awaitBody(
        Request.Builder()
            .url("${RemoteHosts.EZTV_API_URL}?imdb_id=$digits&limit=$RESULT_LIMIT&page=$page")
            .get()
            .build()
    )

    internal fun pageCount(totalRows: Int): Int =
        ((totalRows.coerceAtLeast(0) + RESULT_LIMIT - 1) / RESULT_LIMIT).coerceIn(1, MAX_PAGES)

    internal fun parseEztvResponse(body: String): List<UnifiedTorrent> {
        val root = JSONObject(body)
        val torrents = root.optJSONArray("torrents")
        val advertisedCount = root.optInt("torrents_count", 0)
        if (torrents == null) {
            if (root.has("torrents_count") && advertisedCount == 0) return emptyList()
            throw IOException("EZTV response is missing torrents")
        }

        val resultCount = minOf(torrents.length(), MAX_SCRAPER_RESULTS)
        val results = ArrayList<UnifiedTorrent>(resultCount)
        for (index in 0 until resultCount) {
            val item = torrents.optJSONObject(index) ?: continue
            val title = item.optString("title").trim().ifEmpty {
                item.optString("filename").trim()
            }.take(MAX_TORRENT_TITLE_CHARS)
            if (title.isEmpty()) continue
            val magnet = item.optString("magnet_url")
                .trim()
                .takeIf { it.length <= MAX_MAGNET_CHARS }
                ?: continue
            val infoHash = extractHashFromMagnet(magnet)
            if (infoHash.isEmpty()) continue
            val encodedTitle = URLEncoder.encode(title, Charsets.UTF_8.name())
                .replace("+", "%20")
            val canonicalMagnet = "magnet:?xt=urn:btih:$infoHash&dn=$encodedTitle"

            val rawSize = item.opt("size_bytes")
            val sizeBytes = ((rawSize as? Number)?.toLong()
                ?: (rawSize as? String)?.toLongOrNull())
                ?.takeIf { it > 0L }
            val uploadDate = item.optLong("date_released_unix", 0L)
                .takeIf { it > 0L }
                ?.toString()
            val sourcePage = firstTrustedHttpsUrl(
                item.optString("episode_url"),
                item.optString("torrent_url")
            )

            results += UnifiedTorrent(
                infoHash = infoHash,
                title = title,
                magnetUrl = canonicalMagnet,
                size = sizeBytes?.let { normalizeSize("$it B") } ?: "N/A",
                seeds = item.optInt("seeds", 0).coerceAtLeast(0),
                peers = item.optInt("peers", 0).coerceAtLeast(0),
                quality = extractQuality(title),
                source = source.name,
                language = detectLanguage(title, source.name) ?: "EN",
                uploadDate = uploadDate,
                seasonEpisode = extractSeasonEpisode(title),
                originalLink = sourcePage,
                isSeries = true
            )
        }
        return results
    }

    private fun firstTrustedHttpsUrl(vararg values: String): String? = values.firstNotNullOfOrNull { value ->
        value.trim().takeIf { it.length <= MAX_SOURCE_URL_CHARS }?.toHttpUrlOrNull()?.takeIf { url ->
            url.isHttps && RemoteHosts.eztvLinkHostSuffixes.any { host ->
                url.host == host || url.host.endsWith(".$host")
            }
        }?.toString()
    }

    private companion object {
        const val RESULT_LIMIT = 100
        /** 2,000 releases: covers even Grey's Anatomy (1,549) while bounding memory. */
        const val MAX_PAGES = 20
        const val PARALLEL_PAGES = 4
        const val EXTRA_PAGES_TIMEOUT_MS = 5_000L
        val IMDB_IN_QUERY = Regex("""(?i)\btt\d{5,10}\b""")
    }
}

package io.github.flavyu22.movietorrentsearchtv.repository

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.github.flavyu22.movietorrentsearchtv.BuildConfig
import io.github.flavyu22.movietorrentsearchtv.config.RemoteHosts
import io.github.flavyu22.movietorrentsearchtv.security.TorrserverReleaseUrlPolicy
import io.github.flavyu22.movietorrentsearchtv.util.TorrServerVersion
import io.github.flavyu22.movietorrentsearchtv.util.readUpTo
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume

/**
 * Upstream release feed for the informational TorrServer update notice. Only the canonical
 * allow-listed GitHub API URL is ever requested ([TorrserverReleaseUrlPolicy]), redirects are
 * never followed, and the parsed tag name is the only value consumed — no asset URL, digest or
 * download is exposed, so this feed can never trigger an install. Results are memoized for
 * [CACHE_TTL_MS] because the answer only changes when upstream publishes a release.
 */
object TorrserverReleaseRepository {
    const val LATEST_RELEASE_URL = RemoteHosts.TORRSERVER_RELEASES_API_URL
    private const val MAX_RELEASE_BYTES = 512L * 1024L
    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L

    data class LatestRelease(val tagName: String)

    // Overridable for JVM unit tests (mockwebserver3 plus a loopback allow-list), the same
    // hook contract UpdateInstaller uses; the production defaults stay the trusted release
    // policy and the hardened client built below. Tests must restore every hook afterwards.
    internal var urlValidator: (String) -> String? = TorrserverReleaseUrlPolicy::validate
    internal var client: OkHttpClient = buildClient()
    internal var releaseUrl: String = LATEST_RELEASE_URL

    private data class Cached(val release: LatestRelease, val fetchedAtMs: Long)
    private val cache = AtomicReference<Cached?>(null)

    /** Drops the memoized release; the next [fetchLatest] hits the network again. */
    fun invalidateCache() {
        cache.set(null)
    }

    suspend fun fetchLatest(): LatestRelease? {
        cache.get()?.let { cached ->
            if (System.currentTimeMillis() - cached.fetchedAtMs < CACHE_TTL_MS) return cached.release
        }
        val fetched = requestLatest() ?: return null
        cache.set(Cached(fetched, System.currentTimeMillis()))
        return fetched
    }

    internal suspend fun requestLatest(url: String = releaseUrl): LatestRelease? =
        withContext(Dispatchers.IO) {
            val validated = urlValidator(url) ?: return@withContext null
            val request = Request.Builder()
                .url(validated)
                .header("Accept", "application/vnd.github+json")
                // The GitHub API rejects requests without a User-Agent.
                .header("User-Agent", "MovieTorrentSearchTV/${BuildConfig.VERSION_NAME}")
                .get()
                .build()
            val response = execute(request) ?: return@withContext null
            response.use {
                if (!it.isSuccessful) return@use null
                val body = it.body
                if (body.contentLength() > MAX_RELEASE_BYTES) return@use null
                val bytes = body.source().readUpTo(MAX_RELEASE_BYTES + 1L)
                if (bytes.size.toLong() > MAX_RELEASE_BYTES) return@use null
                parseRelease(bytes.toString(Charsets.UTF_8))
            }
        }

    private fun parseRelease(json: String): LatestRelease? {
        val root = runCatching { JsonParser.parseString(json) }.getOrNull() as? JsonObject
            ?: return null
        val tagName = root.get("tag_name")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString
            ?: return null
        // Reject tags the version grammar cannot compare, so the notice never renders an
        // ordering claim it cannot support.
        if (TorrServerVersion.parse(tagName) == null) return null
        return LatestRelease(tagName)
    }

    private suspend fun execute(request: Request): Response? =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isCancelled) continuation.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    continuation.resume(response) { _, cancelledResponse, _ ->
                        cancelledResponse.close()
                    }
                }
            })
        }

    private fun buildClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        // Redirects are never followed: the feed is one exact allow-listed URL.
        .followRedirects(false)
        .followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            if (urlValidator(chain.request().url.toString()) == null) {
                throw IOException("TorrServer release feed host is not trusted")
            }
            chain.proceed(chain.request())
        }
        .build()

    /** Restores production defaults and forgets the memoized release (test hygiene). */
    internal fun resetForTest() {
        urlValidator = TorrserverReleaseUrlPolicy::validate
        client = buildClient()
        releaseUrl = LATEST_RELEASE_URL
        invalidateCache()
    }
}
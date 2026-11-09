package io.github.flavyu22.movietorrentsearchtv.repository

import java.net.URL
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * JVM tests for the informational TorrServer release feed. The transport runs against a
 * loopback mockwebserver3 instance through the same injectable hook contract
 * [UpdateInstallerTest] uses; [tearDown] always restores the production defaults via
 * [TorrserverReleaseRepository.resetForTest].
 */
class TorrserverReleaseRepositoryTest {

    private lateinit var server: MockWebServer

    /** Redirects must never be auto-followed; the feed is one exact URL. */
    private val testClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
        TorrserverReleaseRepository.resetForTest()
    }

    /** Allows only the literal release path on the running mock server host/port. */
    private fun installLoopbackValidator() {
        val port = server.port
        TorrserverReleaseRepository.urlValidator = { url ->
            runCatching {
                val parsed = URL(url)
                if (parsed.protocol == "http" && parsed.port == port && parsed.path == RELEASE_PATH) url else null
            }.getOrNull()
        }
        TorrserverReleaseRepository.client = testClient
        TorrserverReleaseRepository.releaseUrl = server.url(RELEASE_PATH).toString()
    }

    private fun jsonResponse(json: String): MockResponse =
        MockResponse.Builder().code(200).body(Buffer().writeUtf8(json)).build()

    @Test
    fun parsesTheLatestTagName() = runBlocking {
        installLoopbackValidator()
        server.enqueue(
            jsonResponse(
                """{"tag_name":"MatriX.150","name":"MatriX.150","draft":false,"prerelease":false}""",
            ),
        )

        assertEquals(
            TorrserverReleaseRepository.LatestRelease("MatriX.150"),
            TorrserverReleaseRepository.requestLatest(),
        )
    }

    @Test
    fun rejectsUnparseableOrMissingTags() = runBlocking {
        installLoopbackValidator()
        server.enqueue(jsonResponse("""{"tag_name":"MatriX-150"}"""))
        server.enqueue(jsonResponse("""{"name":"MatriX.150"}"""))
        server.enqueue(jsonResponse("""{"tag_name":150}"""))
        server.enqueue(jsonResponse("""["MatriX.150"]"""))
        server.enqueue(jsonResponse("""not json at all"""))

        repeat(5) { assertNull(TorrserverReleaseRepository.requestLatest()) }
    }

    @Test
    fun rejectsHttpFailuresAndNeverFollowsRedirects() = runBlocking {
        installLoopbackValidator()
        server.enqueue(MockResponse.Builder().code(404).build())
        server.enqueue(
            MockResponse.Builder().code(302)
                .addHeader("Location", "https://evil.example/")
                .build(),
        )

        assertNull(TorrserverReleaseRepository.requestLatest())
        assertNull(TorrserverReleaseRepository.requestLatest())
        // Only the two original requests reached the server; the redirect was not followed.
        assertEquals(2, server.requestCount.toInt())
    }

    @Test
    fun rejectsOversizedBodies() = runBlocking {
        installLoopbackValidator()
        server.enqueue(jsonResponse(String(ByteArray(513 * 1024) { 0x61 })))

        assertNull(TorrserverReleaseRepository.requestLatest())
    }

    @Test
    fun productionPolicyRejectsAnyUrlThatIsNotTheCanonicalFeed() = runBlocking {
        // Default hooks stay installed: the loopback mock URL must never be requested.
        assertNull(TorrserverReleaseRepository.requestLatest(server.url(RELEASE_PATH).toString()))
        assertEquals(0, server.requestCount.toInt())
    }

    @Test
    fun memoizesTheReleaseWithinTheCacheWindow() = runBlocking {
        installLoopbackValidator()
        server.enqueue(jsonResponse("""{"tag_name":"MatriX.150"}"""))
        server.enqueue(jsonResponse("""{"tag_name":"MatriX.151"}"""))

        assertEquals(
            TorrserverReleaseRepository.LatestRelease("MatriX.150"),
            TorrserverReleaseRepository.fetchLatest(),
        )
        // Cache hit — the second enqueued response is never consumed.
        assertEquals(
            TorrserverReleaseRepository.LatestRelease("MatriX.150"),
            TorrserverReleaseRepository.fetchLatest(),
        )
        assertEquals(1, server.requestCount.toInt())

        TorrserverReleaseRepository.invalidateCache()
        assertEquals(
            TorrserverReleaseRepository.LatestRelease("MatriX.151"),
            TorrserverReleaseRepository.fetchLatest(),
        )
        assertEquals(2, server.requestCount.toInt())
    }

    private companion object {
        const val RELEASE_PATH = "/repos/YouROK/TorrServer/releases/latest"
    }
}
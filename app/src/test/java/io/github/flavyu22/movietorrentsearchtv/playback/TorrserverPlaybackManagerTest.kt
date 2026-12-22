package io.github.flavyu22.movietorrentsearchtv.playback

import com.google.gson.JsonParser
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverCredentials
import java.io.BufferedInputStream
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrserverPlaybackManagerTest {
    @Test
    fun addsEphemerallyAndStreamsOnlyAConfirmedMediaFile() = runBlocking {
        val hash = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        TestHttpServer(
            listOf(
                200 to """{"hash":"$hash"}""",
                200 to """{
                    "file_stats":[
                        {"id":0,"path":"sample.mkv","length":1024},
                        {"id":7,"path":"Feature Film.mkv","length":734003200}
                    ]
                }""".trimIndent(),
                // /stream?…&preload răspunde 401 după ce preload-ul se termină.
                401 to "{}",
                200 to """{"preload_size":104857600,"preloaded_bytes":104857600}"""
            )
        ).use { server ->
            val manager = TorrserverPlaybackManager(server.baseUrl, OkHttpClient.Builder().build())

            val result = manager.resolveStream(
                "magnet:?xt=urn:btih:$hash",
                "A \"quoted\" title"
            )

            assertTrue("result=$result paths=${server.paths}", result is PlaybackResult.Stream)
            val stream = result as PlaybackResult.Stream
            assertTrue(stream.url.contains("/stream/Feature%20Film.mkv"))
            assertTrue(stream.url.contains("index=7"))
            assertFalse(stream.url.contains("index=0"))
            // Playerul primește URL-ul de redare, nu pe cel de preload.
            assertTrue(stream.url.endsWith("&play"))
            assertFalse(stream.url.contains("preload"))
            assertEquals("/torrents", server.paths[0])
            assertEquals("/torrents", server.paths[1])
            // Cache-ul serverului trebuie încălzit înainte de handoff, altfel fișierele
            // mari fac buffering repetat.
            assertTrue(
                "paths=${server.paths}",
                server.paths.any { it.startsWith("/stream/") && it.contains("&preload") }
            )

            val addJson = JsonParser.parseString(server.bodies.first()).asJsonObject
            assertFalse(addJson.get("save_to_db").asBoolean)
            assertEquals("A \"quoted\" title", addJson.get("title").asString)
        }
    }

    @Test
    fun prefersTheLargestFileThatStaysStreamable() = runBlocking {
        val hash = "eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"
        TestHttpServer(
            listOf(
                200 to """{"hash":"$hash"}""",
                200 to """{
                    "file_stats":[
                        {"id":3,"path":"Feature.2160p.Remux.mkv","length":32212254720},
                        {"id":5,"path":"Feature.1080p.mkv","length":4294967296}
                    ]
                }""".trimIndent(),
                401 to "{}",
                // preloadCache == 0 pe server: warm-up-ul nu trebuie să aștepte nimic.
                200 to "{}"
            )
        ).use { server ->
            val result = TorrserverPlaybackManager(server.baseUrl, OkHttpClient.Builder().build())
                .resolveStream("magnet:?xt=urn:btih:$hash", "Feature")

            assertTrue("result=$result paths=${server.paths}", result is PlaybackResult.Stream)
            val stream = result as PlaybackResult.Stream
            assertTrue(stream.url.contains("/stream/Feature.1080p.mkv"))
            assertTrue(stream.url.contains("index=5"))
            assertFalse(stream.url.contains("index=3"))
        }
    }

    @Test
    fun fallsBackToTheSmallestCandidateWhenEveryMediaFileIsOversized() = runBlocking {
        val hash = "ffffffffffffffffffffffffffffffffffffffff"
        TestHttpServer(
            listOf(
                200 to """{"hash":"$hash"}""",
                200 to """{
                    "file_stats":[
                        {"id":2,"path":"Feature.Remux.mkv","length":64424509440},
                        {"id":4,"path":"Feature.2160p.mkv","length":32212254720}
                    ]
                }""".trimIndent(),
                401 to "{}",
                200 to "{}"
            )
        ).use { server ->
            val result = TorrserverPlaybackManager(server.baseUrl, OkHttpClient.Builder().build())
                .resolveStream("magnet:?xt=urn:btih:$hash", "Feature")

            assertTrue("result=$result paths=${server.paths}", result is PlaybackResult.Stream)
            val stream = result as PlaybackResult.Stream
            assertTrue(stream.url.contains("/stream/Feature.2160p.mkv"))
            assertTrue(stream.url.contains("index=4"))
            assertFalse(stream.url.contains("index=2"))
        }
    }

    @Test
    fun playsTheEpisodeNamedByTheTitleInsteadOfTheLargestFile() = runBlocking {
        val hash = "abababababababababababababababababababab"
        TestHttpServer(
            listOf(
                200 to """{"hash":"$hash"}""",
                200 to """{
                    "file_stats":[
                        {"id":1,"path":"Show/Show.S02E04.mkv","length":2147483648},
                        {"id":2,"path":"Show/Show.S02E05.mkv","length":41943040}
                    ]
                }""".trimIndent(),
                401 to "{}",
                200 to "{}"
            )
        ).use { server ->
            val result = TorrserverPlaybackManager(server.baseUrl, OkHttpClient.Builder().build())
                .resolveStream("magnet:?xt=urn:btih:$hash", "Show S02E05 1080p")

            assertTrue("result=$result", result is PlaybackResult.Stream)
            assertTrue((result as PlaybackResult.Stream).url.contains("index=2"))
        }
    }

    @Test
    fun asksForTheEpisodeOfASeasonPackAndPlaysTheChosenOne() = runBlocking {
        val hash = "cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd"
        val files = 200 to """{
            "file_stats":[
                {"id":1,"path":"Show/Show.S01E10.mkv","length":2147483648},
                {"id":2,"path":"Show/Show.S01E02.mkv","length":41943040},
                {"id":3,"path":"Show/Sample/show.sample.mkv","length":31943040}
            ]
        }""".trimIndent()
        TestHttpServer(
            listOf(
                200 to """{"hash":"$hash"}""", files,
                200 to """{"hash":"$hash"}""", files, 401 to "{}", 200 to "{}"
            )
        ).use { server ->
            val manager = TorrserverPlaybackManager(server.baseUrl, OkHttpClient.Builder().build())
            val magnet = "magnet:?xt=urn:btih:$hash"

            val choice = manager.resolveStream(magnet, "Show S01 1080p", isSeries = true)
            assertEquals(listOf(2, 1), (choice as PlaybackResult.ChooseFile).files.map { it.id })

            val result = manager.resolveStream(magnet, "Show S01 1080p", isSeries = true, fileId = 2)
            assertTrue("result=$result", result is PlaybackResult.Stream)
            assertTrue((result as PlaybackResult.Stream).url.contains("index=2"))
            assertEquals("Show.S01E02", result.title)
        }
    }

    @Test
    fun sendsTheLoginToTheServerButNeverToThePlayer() = runBlocking {
        val hash = "efefefefefefefefefefefefefefefefefefefef"
        TestHttpServer(
            listOf(
                200 to """{"hash":"$hash"}""",
                200 to """{"file_stats":[{"id":1,"path":"Film.mkv","length":734003200}]}""",
                401 to "{}",
                200 to "{}"
            )
        ).use { server ->
            val login = TorrserverCredentials.Login("user", "p\u0103rola").authorization()
            val result = TorrserverPlaybackManager(
                server.baseUrl, OkHttpClient.Builder().build(), login
            ).resolveStream("magnet:?xt=urn:btih:$hash", "Film")

            assertTrue("result=$result", result is PlaybackResult.Stream)
            assertFalse((result as PlaybackResult.Stream).url.contains("user"))
            assertTrue(server.authorizations.all { it == login })
        }
    }

    @Test
    fun namesTheReasonOfAFailure() = runBlocking {
        val hash = "acacacacacacacacacacacacacacacacacacacac"
        suspend fun reasonFor(vararg responses: Pair<Int, String>): PlaybackFailure =
            TestHttpServer(responses.toList()).use { server ->
                val result =
                    TorrserverPlaybackManager(server.baseUrl, OkHttpClient.Builder().build())
                        .resolveStream("magnet:?xt=urn:btih:$hash", "Film")
                (result as PlaybackResult.Failed).reason
            }

        assertEquals(PlaybackFailure.AUTH_REQUIRED, reasonFor(401 to ""))
        assertEquals(PlaybackFailure.SERVER_ERROR, reasonFor(500 to ""))
        assertEquals(
            PlaybackFailure.NO_VIDEO_FILE,
            reasonFor(
                200 to """{"hash":"$hash"}""",
                200 to """{"file_stats":[{"id":1,"path":"setup.exe","length":734003200}]}"""
            )
        )
        val closedPort = ServerSocket(0).use { it.localPort }
        assertEquals(
            PlaybackResult.Failed(PlaybackFailure.SERVER_UNREACHABLE),
            TorrserverPlaybackManager("http://127.0.0.1:$closedPort")
                .resolveStream("magnet:?xt=urn:btih:$hash", "Film")
        )
    }

    @Test
    fun aRangeInTheTitleIsNotOneEpisode() {
        assertEquals(2 to 5, EpisodeFileMatcher.parseSingle("Show S02E05-720p"))
        assertEquals(2 to 5, EpisodeFileMatcher.parseSingle("Show.S02E05.1080p.WEB"))
        assertNull(EpisodeFileMatcher.parseSingle("Show S01E01-E10 1080p"))
        assertNull(EpisodeFileMatcher.parseSingle("Show S01E01-10"))
        assertNull(EpisodeFileMatcher.parseSingle("Show S01E01E02"))
    }

    @Test
    fun readsEpisodesWithoutMistakingCodecsForThem() {
        assertEquals(2 to 5, EpisodeFileMatcher.parse("Show.s02.e05.mkv"))
        assertEquals(1 to 7, EpisodeFileMatcher.parse("Show 1x07.avi"))
        assertNull(EpisodeFileMatcher.parse("Show S02 DDP5.1x264"))
        assertNull(EpisodeFileMatcher.parse("Show.1920x1080.mkv"))
    }

    @Test
    fun warmupBudgetNeverPushesResolvePastItsOuterTimeout() {
        val capMs = 30_000L
        val marginMs = 2_000L
        val now = System.nanoTime()

        // Buget din belșug: warm-up-ul folosește propriul plafon.
        assertEquals(
            capMs,
            preloadWarmupBudgetMs(
                deadlineNanos = now + TimeUnit.SECONDS.toNanos(60),
                nowNanos = now,
                capMs = capMs,
                marginMs = marginMs,
            )
        )

        // Fază de metadate deja lentă: warm-up-ul se taie la ce a mai rămas din buget.
        assertEquals(
            8_000L,
            preloadWarmupBudgetMs(
                deadlineNanos = now + TimeUnit.SECONDS.toNanos(10),
                nowNanos = now,
                capMs = capMs,
                marginMs = marginMs,
            )
        )

        // Buget epuizat: rezultat negativ, deci apelantul sare peste warm-up și returnează
        // imediat URL-ul valid, în loc să riște un fallback de la timeout-ul extern.
        assertTrue(
            preloadWarmupBudgetMs(
                deadlineNanos = now + TimeUnit.SECONDS.toNanos(1),
                nowNanos = now,
                capMs = capMs,
                marginMs = marginMs,
            ) < 0L
        )
    }

    @Test
    fun reportsAServerErrorInsteadOfGuessingFileZero() = runBlocking {
        val hash = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        TestHttpServer(
            listOf(
                200 to """{"hash":"$hash"}""",
                400 to """{"error":"metadata unavailable"}"""
            )
        ).use { server ->
            val result = TorrserverPlaybackManager(
                server.baseUrl,
                OkHttpClient.Builder().build()
            )
                .resolveStream("magnet:?xt=urn:btih:$hash", "Example")

            assertEquals(PlaybackResult.Failed(PlaybackFailure.SERVER_ERROR), result)
            assertFalse(server.paths.any { it == "/settings" })
        }
    }

    @Test
    fun parsesEncodedXtWithoutTrustingEncodedParametersInsideDisplayName() {
        val realHash = "cccccccccccccccccccccccccccccccccccccccc"
        val fakeHash = "dddddddddddddddddddddddddddddddddddddddd"
        val manager = TorrserverPlaybackManager("http://127.0.0.1:8090")

        assertEquals(
            realHash,
            manager.extractInfoHash(
                "magnet:?dn=Name%26xt%3Durn%3Abtih%3A$fakeHash" +
                "&xt=urn%3Abtih%3A$realHash"
            )
        )
        assertNull(manager.extractInfoHash("magnet:?dn=btih:$fakeHash"))
        assertNull(
            manager.extractInfoHash(
                "magnet:?XT=urn:btih:$fakeHash&xt=urn:btih:$realHash"
            )
        )
    }

    private class TestHttpServer(
        private val responses: List<Pair<Int, String>>
    ) : AutoCloseable {
        private val socket = ServerSocket(0)
        val paths: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val authorizations: MutableList<String?> =
            Collections.synchronizedList(mutableListOf())
        val bodies: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val baseUrl = "http://127.0.0.1:${socket.localPort}"
        private val worker = thread(isDaemon = true, name = "torrserver-test") {
            responses.forEach { (status, responseBody) ->
                val connection = socket.accept()
                connection.use { client ->
                    val input = BufferedInputStream(client.getInputStream())
                    val requestLine = readAsciiLine(input)
                    paths += requestLine.split(' ').getOrElse(1) { "" }
                    var contentLength = 0
                    var authorization: String? = null
                    while (true) {
                        val header = readAsciiLine(input)
                        if (header.isEmpty()) break
                        if (header.startsWith("Authorization:", ignoreCase = true)) {
                            authorization = header.substringAfter(':').trim()
                        }
                        if (header.startsWith("Content-Length:", ignoreCase = true)) {
                            contentLength = header.substringAfter(':').trim().toInt()
                        }
                    }
                    authorizations += authorization
                    val requestBody = ByteArray(contentLength)
                    var offset = 0
                    while (offset < requestBody.size) {
                        val read = input.read(requestBody, offset, requestBody.size - offset)
                        if (read < 0) break
                        offset += read
                    }
                    bodies += requestBody.toString(StandardCharsets.UTF_8)

                    val bytes = responseBody.toByteArray(StandardCharsets.UTF_8)
                    val reason = if (status in 200..299) "OK" else "Error"
                    client.getOutputStream().apply {
                        write(
                            "HTTP/1.1 $status $reason\r\n".toByteArray(StandardCharsets.US_ASCII)
                        )
                        write("Content-Type: application/json\r\n".toByteArray(StandardCharsets.US_ASCII))
                        write("Content-Length: ${bytes.size}\r\n".toByteArray(StandardCharsets.US_ASCII))
                        write("Connection: close\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
                        write(bytes)
                        flush()
                    }
                }
            }
        }

        override fun close() {
            socket.close()
            worker.join(1_000)
        }

        private fun readAsciiLine(input: BufferedInputStream): String {
            val bytes = ArrayList<Byte>()
            while (true) {
                val value = input.read()
                if (value < 0 || value == '\n'.code) break
                if (value != '\r'.code) bytes += value.toByte()
            }
            return bytes.toByteArray().toString(StandardCharsets.US_ASCII)
        }
    }
}

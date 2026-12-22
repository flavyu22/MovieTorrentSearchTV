package io.github.flavyu22.movietorrentsearchtv.playback

import android.app.PendingIntent
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri
import io.github.flavyu22.movietorrentsearchtv.model.AppStrings
import io.github.flavyu22.movietorrentsearchtv.config.ExternalPackages
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverEndpoint
import io.github.flavyu22.movietorrentsearchtv.util.readUpTo
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// ─── Rezultat playback ─────────────────────────────────────────────────────────
sealed class PlaybackResult {
    data class Stream(
        val url: String,
        val title: String,
        val infoHash: String,
        val file: TorrentVideoFile,
    ) : PlaybackResult()

    /** The torrent holds several episodes; resolve again with the id of the chosen file. */
    data class ChooseFile(val files: List<TorrentVideoFile>) : PlaybackResult()

    data class Failed(val reason: PlaybackFailure) : PlaybackResult()
}

/** Why TorrServer could not play a torrent. */
enum class PlaybackFailure {
    SERVER_UNREACHABLE,
    AUTH_REQUIRED,
    SERVER_ERROR,

    /** No peer sent the file list in time. */
    NO_PEERS,
    NO_VIDEO_FILE,
}

// ─── Manager separat de Composable — testabil, curat ──────────────────────────
class TorrserverPlaybackManager(
    private val baseUrl: String,
    private val client: OkHttpClient = defaultClient(),
    /** `Authorization` header for a password-protected server; never part of the stream URL. */
    private val authorization: String? = null,
) {
    private val normalizedBaseUrl = TorrserverEndpoint.normalize(baseUrl).orEmpty()

    // Cererea de preload blochează pe server până se descarcă `cacheSize * preloadCache%`,
    // deci are nevoie de un callTimeout mult mai mare decât cel al apelurilor API scurte.
    // Derivat din clientul primit, ca să împartă connection pool-ul și dispatcher-ul.
    private val preloadClient: OkHttpClient = client.newBuilder()
        .callTimeout(PRELOAD_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(PRELOAD_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    // Extensii media suportate de Torrserver
    private val mediaExtensions = setOf(
        "mp4", "mkv", "avi", "ts", "mov", "m4v",
        "wmv", "flv", "webm", "mpg", "mpeg", "m2ts"
    )

    /**
     * Extrage info-hash dintr-un magnet URL.
     * Suportă: btih:HASH, xt=urn:btih:HASH (Hex 40 sau Base32 32 chars).
     */
    fun extractInfoHash(magnetUrl: String): String? {
        if (magnetUrl.length !in 1..MAX_LINK_LENGTH) return null
        if (magnetUrl.startsWith("magnet:?", ignoreCase = true)) {
            if ('#' in magnetUrl) return null
            val rawQuery = magnetUrl.substringAfter('?', "").substringBefore('#')
            var exactTopic: String? = null
            var exactTopicCount = 0
            for (parameter in rawQuery.split('&')) {
                val name = decodeComponent(parameter.substringBefore('=')) ?: continue
                if (!name.equals("xt", ignoreCase = true)) continue
                exactTopicCount++
                if (exactTopicCount > 1) return null
                val value = decodeComponent(parameter.substringAfter('=', ""))?.trim().orEmpty()
                if (!value.startsWith(BTIH_PREFIX, ignoreCase = true)) return null
                exactTopic = normalizeInfoHash(value.substring(BTIH_PREFIX.length)) ?: return null
            }
            return exactTopic.takeIf { exactTopicCount == 1 }
        }
        return DIRECT_BTIH.find(magnetUrl)?.groupValues?.getOrNull(1)?.let(::normalizeInfoHash)
    }

    /**
     * Adaugă magnetul în Torrserver și construiește URL stream.
     * Rulează pe Dispatchers.IO — nu bloca Main thread.
     *
     * @param isSeries a torrent with several videos is then a pack to choose an episode from
     * @param fileId the file picked from an earlier [PlaybackResult.ChooseFile]. The torrent is
     * added again, because the server may have dropped it while the list was open.
     */
    suspend fun resolveStream(
        link: String,
        title: String,
        fallbackInfoHash: String? = null,
        isSeries: Boolean = false,
        fileId: Int? = null,
    ): PlaybackResult = try {
        withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                resolveWithinBudget(link, title, fallbackInfoHash, isSeries, fileId)
            }
        } ?: PlaybackResult.Failed(PlaybackFailure.NO_PEERS)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        PlaybackResult.Failed(PlaybackFailure.SERVER_ERROR)
    }

    private suspend fun resolveWithinBudget(
        link: String,
        title: String,
        fallbackInfoHash: String?,
        isSeries: Boolean,
        fileId: Int?,
    ): PlaybackResult {
        val unreachable = PlaybackResult.Failed(PlaybackFailure.SERVER_UNREACHABLE)
        val rejected = PlaybackResult.Failed(PlaybackFailure.SERVER_ERROR)
        if (normalizedBaseUrl.isBlank()) return unreachable
        if (link.length !in 1..MAX_LINK_LENGTH) return rejected
        // Limita bugetului extern (`withTimeoutOrNull(RESOLVE_TIMEOUT_MS)` din `resolveStream`).
        // Warm-up-ul se dimensionează după ce a mai rămas din ea, ca un timeout extern să nu
        // poată transforma un URL deja valid în eroare.
        val budgetDeadlineNanos =
            System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(RESOLVE_TIMEOUT_MS)
        val suppliedHash = normalizeInfoHash(fallbackInfoHash) ?: extractInfoHash(link)
        val addBody = JsonObject().apply {
            addProperty("action", "add")
            addProperty("link", link)
            addProperty("title", title.take(MAX_TITLE_LENGTH))
            addProperty("save_to_db", false)
        }.toString()
        val addRequest = jsonPost("$normalizedBaseUrl/torrents", addBody)
        val addResponse = try {
            executeBounded(addRequest)
        } catch (_: IOException) {
            return unreachable
        }
        if (addResponse.code !in 200..299) return httpFailure(addResponse.code)

        val serverHash = try {
            JsonParser.parseString(addResponse.body).asJsonObject
                .stringOrNull("hash")
                .let(::normalizeInfoHash)
        } catch (_: RuntimeException) {
            null
        }
        val infoHash = serverHash ?: suppliedHash ?: return rejected
        val getBody = JsonObject().apply {
            addProperty("action", "get")
            addProperty("hash", infoHash)
        }.toString()
        var consecutiveFailures = 0

        for (iteration in 0 until MAX_METADATA_POLLS) {
            val response = try {
                executeBounded(jsonPost("$normalizedBaseUrl/torrents", getBody))
            } catch (_: IOException) {
                consecutiveFailures++
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) return unreachable
                delay(POLL_INTERVAL_MS)
                continue
            }

            if (response.code !in 200..299) {
                if (response.code in TERMINAL_HTTP_CODES) return httpFailure(response.code)
                consecutiveFailures++
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                    return httpFailure(response.code)
                }
            } else {
                // Null until a peer has sent the torrent's file list.
                val files = try {
                    parseVideoFiles(JsonParser.parseString(response.body).asJsonObject)
                        .also { consecutiveFailures = 0 }
                } catch (_: RuntimeException) {
                    consecutiveFailures++
                    null
                }
                val selection = when {
                    files == null -> null
                    fileId != null -> files.firstOrNull { it.id == fileId }
                        ?.let(FileSelection::Play) ?: FileSelection.None
                    else -> TorrentFileSelector.select(files, title, isSeries)
                }
                // Never guess index=0: archives often start with a sample, subtitle or image.
                if (selection == FileSelection.None) {
                    return PlaybackResult.Failed(PlaybackFailure.NO_VIDEO_FILE)
                }
                if (selection is FileSelection.Choose) {
                    return PlaybackResult.ChooseFile(selection.files)
                }
                val selectedFile = (selection as? FileSelection.Play)?.file
                if (selectedFile != null) {
                    val encodedName = URLEncoder.encode(selectedFile.name, Charsets.UTF_8.name())
                        .replace("+", "%20")
                    val streamUrl = "$normalizedBaseUrl/stream/$encodedName" +
                        "?link=$infoHash&index=${selectedFile.id}&play"
                    if (streamUrl.length > MAX_STREAM_URL_LENGTH) return rejected
                    // La fișierele mari playerul extern face buffering repetat pentru că
                    // primește URL-ul când în cache-ul serverului sunt zero octeți.
                    // Warm-up-ul este strict opțional: URL-ul este deja valid aici, deci
                    // un eșec sau un timeout nu pot degrada rezultatul în eroare. Bugetul
                    // lui este tăiat și la ce a mai rămas din `RESOLVE_TIMEOUT_MS`, ca
                    // așteptarea să nu împingă rezolvarea dincolo de timeout-ul extern —
                    // acolo `withTimeoutOrNull` ar returna null și am pierde URL-ul valid.
                    val warmupBudgetMs = preloadWarmupBudgetMs(
                        deadlineNanos = budgetDeadlineNanos,
                        nowNanos = System.nanoTime(),
                        capMs = PRELOAD_WARMUP_MS,
                        marginMs = WARMUP_BUDGET_MARGIN_MS,
                    )
                    if (warmupBudgetMs > 0L) {
                        withTimeoutOrNull(warmupBudgetMs) {
                            warmServerCache(infoHash, selectedFile.id, encodedName, getBody)
                        }
                    }
                    val playerTitle =
                        if (fileId == null) title else selectedFile.name.substringBeforeLast('.')
                    return PlaybackResult.Stream(streamUrl, playerTitle, infoHash, selectedFile)
                }
            }

            if (iteration + 1 < MAX_METADATA_POLLS) delay(POLL_INTERVAL_MS)
        }
        return PlaybackResult.Failed(PlaybackFailure.NO_PEERS)
    }

    private fun httpFailure(code: Int) = PlaybackResult.Failed(
        if (code == 401 || code == 403) PlaybackFailure.AUTH_REQUIRED
        else PlaybackFailure.SERVER_ERROR
    )

    /**
     * Încălzește cache-ul Torrserver înainte ca playerul extern să ceară primul octet.
     *
     * Torrserver face preload doar la cerere explicită: `GET /stream/<nume>?…&preload`
     * apelează `torr.Preload`, care descarcă blocant `cacheSize * preloadCache / 100`
     * octeți din începutul **și** din sfârșitul fișierului. Fără acest pas serverul intră
     * direct în `tor.Stream()` cu cache-ul gol, iar la fișierele mari — unde bitrate-ul
     * depășește viteza de download a swarm-ului — playerul face buffering repetat.
     *
     * Cererea de preload este lansată separat și nu este anulată de bugetul de aici, ca
     * serverul să continue umplerea cache-ului chiar dacă noi nu mai așteptăm. Așteptarea
     * este doar progresivă: se oprește când `preloaded_bytes >= preload_size` sau imediat
     * când `preload_size` lipsește/este zero (`preloadCache == 0` pe server înseamnă că
     * `torr.Preload` iese fără să descarce nimic), ca să nu adăugăm latență inutilă.
     */
    private suspend fun warmServerCache(
        infoHash: String,
        fileIndex: Int,
        encodedName: String,
        getBody: String,
    ) {
        val preloadUrl = "$normalizedBaseUrl/stream/$encodedName" +
            "?link=$infoHash&index=$fileIndex&preload"
        if (preloadUrl.length > MAX_STREAM_URL_LENGTH) return
        runCatching { startPreload(preloadUrl) }

        for (poll in 0 until MAX_PRELOAD_POLLS) {
            delay(POLL_INTERVAL_MS)
            val status = try {
                val response = executeBounded(jsonPost("$normalizedBaseUrl/torrents", getBody))
                if (response.code !in 200..299) null
                else JsonParser.parseString(response.body).asJsonObject
            } catch (_: IOException) {
                null
            } catch (_: RuntimeException) {
                null
            }
            if (status == null) continue

            val target = status.longOrNull("preload_size") ?: 0L
            if (target <= 0L) return
            val preloaded = status.longOrNull("preloaded_bytes") ?: 0L
            if (preloaded >= target) return
        }
    }

    /**
     * Cerere fire-and-forget: propriul `callTimeout` o limitează, nu coroutine-ul apelant,
     * deci un timeout local nu oprește preload-ul pe server. `/stream` răspunde 401 după ce
     * preload-ul se termină (fără `play`/`m3u` în query); corpul nu ne interesează, doar
     * efectul asupra cache-ului.
     */
    private fun startPreload(url: String) {
        preloadClient.newCall(Request.Builder().url(url).withAuthorization().build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit

            override fun onResponse(call: Call, response: Response) {
                response.close()
            }
        })
    }

    /** The videos of the torrent, or null while the server does not know its files yet. */
    private fun parseVideoFiles(json: JsonObject): List<TorrentVideoFile>? {
        val files = json.getAsJsonArray("file_stats")?.takeIf { it.size() > 0 } ?: return null
        return (0 until minOf(files.size(), MAX_FILE_STATS)).mapNotNull { index ->
            val file = files[index].takeIf { it.isJsonObject }?.asJsonObject
                ?: return@mapNotNull null
            val path = file.stringOrNull("path")
                ?.takeIf { it.length <= MAX_FILE_PATH_LENGTH && it.none(Char::isISOControl) }
                ?.trim()
                ?: return@mapNotNull null
            TorrentVideoFile(
                id = file.intOrNull("id")?.takeIf { it >= 0 } ?: index,
                path = path,
                size = file.longOrNull("length") ?: 0L,
            ).takeIf {
                it.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in mediaExtensions &&
                    it.size > MIN_VIDEO_FILE_BYTES &&
                    it.name.isNotBlank() && it.name.length <= MAX_FILE_NAME_LENGTH
            }
        }
    }

    private fun JsonObject.stringOrNull(name: String): String? = runCatching {
        get(name)?.takeUnless { it.isJsonNull }?.asString
    }.getOrNull()

    private fun JsonObject.intOrNull(name: String): Int? = runCatching {
        get(name)?.takeUnless { it.isJsonNull }?.asInt
    }.getOrNull()

    private fun JsonObject.longOrNull(name: String): Long? = runCatching {
        get(name)?.takeUnless { it.isJsonNull }?.asLong
    }.getOrNull()

    private fun jsonPost(url: String, body: String): Request = Request.Builder()
        .url(url)
        .withAuthorization()
        .post(body.toRequestBody(JSON_MEDIA_TYPE))
        .build()

    private fun Request.Builder.withAuthorization(): Request.Builder =
        authorization?.let { header("Authorization", it) } ?: this

    private suspend fun executeBounded(request: Request): HttpPayload =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isCancelled) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            val body = it.body
                            val length = body.contentLength()
                            if (length > MAX_RESPONSE_BYTES) throw IOException("TorrServer response too large")
                            val bytes = body.source().readUpTo(MAX_RESPONSE_BYTES + 1L)
                            if (bytes.size.toLong() > MAX_RESPONSE_BYTES) {
                                throw IOException("TorrServer response too large")
                            }
                            HttpPayload(it.code, bytes.toString(Charsets.UTF_8))
                        }
                    }
                    if (!continuation.isCancelled) {
                        result.fold(
                            onSuccess = { continuation.resume(it) },
                            onFailure = { continuation.resumeWithException(it) }
                        )
                    }
                }
            })
        }

    private data class HttpPayload(val code: Int, val body: String)

    private companion object {
        val JSON_MEDIA_TYPE = "application/json".toMediaTypeOrNull()
        val INFO_HASH = Regex("""(?i)(?:[a-f0-9]{40}|[a-z2-7]{32})""")
        val DIRECT_BTIH = Regex("""(?i)btih:([a-f0-9]{40}|[a-z2-7]{32})(?:[&#]|$)""")
        val TERMINAL_HTTP_CODES = setOf(400, 401, 403, 405, 410, 422)
        const val BTIH_PREFIX = "urn:btih:"
        const val RESOLVE_TIMEOUT_MS = 95_000L
        const val POLL_INTERVAL_MS = 1_000L

        // A pack with 17 seeds took 18 s to send its file list on a real network.
        const val MAX_METADATA_POLLS = 35
        const val MAX_CONSECUTIVE_FAILURES = 4
        const val PRELOAD_WARMUP_MS = 30_000L

        // Rezervă pentru diferența dintre măsurarea bugetului și dispatch-ul coroutine-ului,
        // plus construcția rezultatului: warm-up-ul trebuie să se termine înaintea timeout-ului
        // extern, nu simultan cu el.
        const val WARMUP_BUDGET_MARGIN_MS = 2_000L
        const val MAX_PRELOAD_POLLS = 30
        const val PRELOAD_CALL_TIMEOUT_SECONDS = 60L
        const val MAX_TITLE_LENGTH = 100
        const val MAX_RESPONSE_BYTES = 2L * 1024L * 1024L
        const val MAX_LINK_LENGTH = 4_096
        const val MAX_STREAM_URL_LENGTH = 4_096
        const val MAX_FILE_STATS = 1_000
        const val MAX_FILE_PATH_LENGTH = 1_024
        const val MAX_FILE_NAME_LENGTH = 255
        const val MIN_VIDEO_FILE_BYTES = 10L * 1024L * 1024L

        // One client for the whole process. A manager is created per details screen, per
        // address change and per external magnet, and each `OkHttpClient.Builder().build()`
        // brings its own connection pool and dispatcher threads that linger until they idle
        // out; sharing the instance also lets consecutive playbacks reuse the keep-alive
        // connection to the TorrServer instead of reconnecting every time.
        private val sharedDefaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .callTimeout(10, TimeUnit.SECONDS)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        }

        fun defaultClient(): OkHttpClient = sharedDefaultClient

        fun normalizeInfoHash(value: String?): String? = value
            ?.trim()
            ?.takeIf(INFO_HASH::matches)
            ?.lowercase(Locale.ROOT)

        fun decodeComponent(value: String): String? = runCatching {
            URLDecoder.decode(value, Charsets.UTF_8.name())
        }.getOrNull()
    }
}

// ─── Buget warm-up — separat ca funcție pură pentru a fi testabilă ─────────────
/**
 * Bugetul rămas pentru warm-up-ul de preload, în milisecunde.
 *
 * `resolveStream` încadrează toată rezolvarea în `withTimeoutOrNull(RESOLVE_TIMEOUT_MS)`. Un
 * warm-up dimensionat fix (30 s) se poate suprapune peste o fază de metadate deja lentă — exact
 * cazul fișierelor mari, cu swarm slab — și ar împinge rezolvarea dincolo de timeout-ul extern,
 * unde rezultatul devine eroare deși URL-ul de stream era valid.
 *
 * [marginMs] acoperă întârzierea dintre măsurare și dispatch, plus construcția rezultatului.
 * Rezultatul poate fi negativ când bugetul este deja epuizat; apelantul sare atunci peste
 * warm-up și returnează imediat URL-ul.
 */
internal fun preloadWarmupBudgetMs(
    deadlineNanos: Long,
    nowNanos: Long,
    capMs: Long,
    marginMs: Long,
): Long = minOf(capMs, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - nowNanos) - marginMs)

// ─── Intent helpers — separat de logica Torrserver ────────────────────────────
object PlaybackIntentHelper {
    private const val TAG = "PlaybackIntentHelper"
    private val nextPlayerChooserRequestCode = AtomicInteger(1_001)

    /**
     * Deschide interfața aplicației TorrServe.
     * Dacă se furnizează un magnetUrl, încearcă să-l trimită direct către aplicație.
     */
    fun openTorrserver(context: Context, magnetUrl: String? = null) {
        val packages = ExternalPackages.torrServePackages
        for (pkg in packages) {
            try {
                val intent = if (magnetUrl != null) {
                    Intent(Intent.ACTION_VIEW, magnetUrl.toUri()).apply {
                        setPackage(pkg)
                    }
                } else {
                    context.packageManager.getLaunchIntentForPackage(pkg)
                }
                
                intent?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(it)
                    return
                }
            } catch (failure: Exception) {
                Log.d(TAG, "External application $pkg unavailable", failure)
            }
        }
    }

    /**
     * Uses the previously selected player, or remembers the first choice from the system chooser.
     * [launch] starts the player for a result. Returns false when nothing could be started.
     */
    fun launchPlayer(
        activity: Activity,
        streamUrl: String,
        title: String,
        startMs: Long,
        strings: AppStrings,
        launch: (Intent) -> Unit,
    ): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(streamUrl.toUri(), "video/*")
            addCategory(Intent.CATEGORY_DEFAULT)
            putExtra("title", title)
            putExtra("name", title)
        }
        PlayerProtocol.putStart(intent, playerPackage = null, startMs = startMs)
        val launchPreferred = {
            launchPreferredApp(activity, intent, PreferredPlayerStore.TYPE_VIDEO) { preferred ->
                PlayerProtocol.putStart(preferred, preferred.component?.packageName, startMs)
                launch(preferred)
            }
        }
        // 1. Încearcă player-ul salvat anterior
        if (launchPreferred()) return true

        // 2. Auto-detectează un player instalat cunoscut
        ExternalPackages.findInstalledVideoPlayer(activity, intent)?.let { detected ->
            PreferredPlayerStore.save(activity, detected, PreferredPlayerStore.TYPE_VIDEO)
            if (launchPreferred()) return true
        }

        // 3. Nicio preferință și niciun player cunoscut — arată chooser-ul
        return try {
            val players = activity.packageManager
                .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            if (players.isNotEmpty() && players.all { PreferredPlayerStore.isTvStub(it.activityInfo.packageName) }) {
                throw ActivityNotFoundException()
            }
            launch(createAppChooser(activity, intent, strings.playWith, PreferredPlayerStore.TYPE_VIDEO))
            true
        } catch (failure: ActivityNotFoundException) {
            Log.w(TAG, "No external video player is available", failure)
            Toast.makeText(activity, strings.installPlayer, Toast.LENGTH_LONG).show()
            false
        } catch (failure: Exception) {
            Log.w(TAG, "Unable to launch an external player", failure)
            Toast.makeText(
                activity,
                strings.playerError.format(strings.actionUnavailableTitle),
                Toast.LENGTH_LONG,
            ).show()
            false
        }
    }

    /**
     * Fallback: deschide magnetul direct (BitTorrent client) sau un URL video.
     * Modificat: Prioritizează TorrServe pentru magnet-uri pentru a evita browserul.
     */
    fun playFallback(
        context: Context,
        url: String,
        title: String,
        isMagnet: Boolean,
        strings: AppStrings,
    ) {
        if (!isMagnet) {
            PlayerRelayActivity.start(context, url, title)
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                putExtra("title", title)
                putExtra("name", title)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }

            // 1. Check for preferred handler (user-selected previously)
            if (launchPreferredApp(context, intent, PreferredPlayerStore.TYPE_MAGNET, context::startActivity)) return

            // 2. Show chooser and remember choice. 
            // The chooser will include all installed apps that handle magnets, including TorrServe and TorrServe Matrix.
            context.startActivity(
                createAppChooser(context, intent, strings.playWith, PreferredPlayerStore.TYPE_MAGNET)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, strings.installBitTorrent, Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(context, strings.actionUnavailableTitle, Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchPreferredApp(
        context: Context,
        intent: Intent,
        type: String,
        launch: (Intent) -> Unit,
    ): Boolean {
        val preferredComponent = PreferredPlayerStore.get(context, type) ?: return false
        if (preferredComponent.packageName == context.packageName) {
            PreferredPlayerStore.clear(context, type)
            return false
        }
        
        val preferredIntent = if (preferredComponent.className.isEmpty()) {
            // Package-level preference (e.g. auto-detected TorrServe)
            Intent(intent).setPackage(preferredComponent.packageName)
        } else {
            Intent(intent).setComponent(preferredComponent)
        }
        
        return try {
            launch(preferredIntent)
            Log.d(TAG, "Launched preferred app ($type): ${preferredComponent.flattenToShortString()}")
            true
        } catch (failure: Exception) {
            Log.w(TAG, "Preferred app failed to start, clearing memory.", failure)
            PreferredPlayerStore.clear(context, type)
            false
        }
    }

    private fun createAppChooser(context: Context, intent: Intent, title: String, type: String): Intent {
        val callbackIntent = Intent(context, PlayerSelectionReceiver::class.java).apply {
            action = PreferredPlayerStore.SELECTION_CALLBACK_ACTION
            putExtra(PreferredPlayerStore.EXTRA_SELECTION_TYPE, type)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        }
        val callback = PendingIntent.getBroadcast(
            context,
            nextPlayerChooserRequestCode.getAndIncrement(),
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_MUTABLE,
        )
        return Intent.createChooser(intent, title, callback.intentSender).apply {
            // This app accepts incoming magnets; never send its own fallback back to itself.
            putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(
                ComponentName(context, io.github.flavyu22.movietorrentsearchtv.MainActivity::class.java),
            ))
        }
    }
}

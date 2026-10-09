package io.github.flavyu22.movietorrentsearchtv.playback

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
    data class Stream(val url: String, val title: String) : PlaybackResult()
    data class Fallback(val magnetUrl: String, val title: String) : PlaybackResult()
    data class Error(val message: String, val magnetUrl: String, val title: String) : PlaybackResult()
}

// ─── Manager separat de Composable — testabil, curat ──────────────────────────
class TorrserverPlaybackManager(
    private val baseUrl: String,
    private val client: OkHttpClient = defaultClient(),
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
     * @return [PlaybackResult] — stream URL dacă reușit, fallback altfel
     */
    suspend fun resolveStream(
        link: String,
        title: String,
        fallbackInfoHash: String? = null,
    ): PlaybackResult = try {
        withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
            withContext(Dispatchers.IO) { resolveWithinBudget(link, title, fallbackInfoHash) }
        } ?: PlaybackResult.Fallback(link, title)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        PlaybackResult.Error("", link, title)
    }

    private suspend fun resolveWithinBudget(
        link: String,
        title: String,
        fallbackInfoHash: String?
    ): PlaybackResult {
        val fallback = PlaybackResult.Fallback(link, title)
        if (normalizedBaseUrl.isBlank() || link.length !in 1..MAX_LINK_LENGTH) return fallback
        // Limita bugetului extern (`withTimeoutOrNull(RESOLVE_TIMEOUT_MS)` din `resolveStream`).
        // Warm-up-ul se dimensionează după ce a mai rămas din ea, ca un timeout extern să nu
        // poată transforma un URL deja valid în fallback.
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
            return fallback
        }
        if (addResponse.code !in 200..299) return fallback

        val serverHash = try {
            JsonParser.parseString(addResponse.body).asJsonObject
                .stringOrNull("hash")
                .let(::normalizeInfoHash)
        } catch (_: RuntimeException) {
            null
        }
        val infoHash = serverHash ?: suppliedHash ?: return fallback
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
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) return fallback
                delay(POLL_INTERVAL_MS)
                continue
            }

            if (response.code !in 200..299) {
                if (response.code in TERMINAL_HTTP_CODES) return fallback
                consecutiveFailures++
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) return fallback
            } else {
                val selectedFile = try {
                    selectStreamableMediaFile(JsonParser.parseString(response.body).asJsonObject).also {
                        consecutiveFailures = 0
                    }
                } catch (_: RuntimeException) {
                    consecutiveFailures++
                    null
                }
                if (selectedFile != null) {
                    val encodedName = URLEncoder.encode(selectedFile.name, Charsets.UTF_8.name())
                        .replace("+", "%20")
                    val streamUrl = "$normalizedBaseUrl/stream/$encodedName" +
                        "?link=$infoHash&index=${selectedFile.id}&play"
                    if (streamUrl.length > MAX_STREAM_URL_LENGTH) return fallback
                    // La fișierele mari playerul extern face buffering repetat pentru că
                    // primește URL-ul când în cache-ul serverului sunt zero octeți.
                    // Warm-up-ul este strict opțional: URL-ul este deja valid aici, deci
                    // un eșec sau un timeout nu pot degrada rezultatul în fallback. Bugetul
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
                    return PlaybackResult.Stream(streamUrl, title)
                }
            }

            if (iteration + 1 < MAX_METADATA_POLLS) delay(POLL_INTERVAL_MS)
        }
        // Never guess index=0: archives often start with a sample, subtitle or image.
        return fallback
    }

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
        preloadClient.newCall(Request.Builder().url(url).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit

            override fun onResponse(call: Call, response: Response) {
                response.close()
            }
        })
    }

    /**
     * Alege fișierul media de redat. Cel mai mare fișier nu este automat și cel mai bun:
     * într-o arhivă cu mai multe variante (1080p + 4K REMUX) varianta cea mai mare are
     * bitrate-ul cel mai mare, exact cazul în care Torrserver nu poate ține pasul cu
     * redarea. Preferăm cel mai mare fișier care rămâne sub [MAX_STREAMABLE_FILE_BYTES];
     * dacă toate candidatele îl depășesc, alegem cel mai mic (bitrate minim) în loc să
     * forțăm varianta cea mai grea.
     */
    private fun selectStreamableMediaFile(json: JsonObject): SelectedFile? {
        val files = json.getAsJsonArray("file_stats") ?: return null
        var bestUnderCap: SelectedFile? = null
        var smallest: SelectedFile? = null
        for (index in 0 until minOf(files.size(), MAX_FILE_STATS)) {
            val element = files[index]
            if (!element.isJsonObject) continue
            val file = element.asJsonObject
            val id = file.intOrNull("id")?.takeIf { it >= 0 } ?: index
            val rawPath = file.stringOrNull("path") ?: continue
            if (rawPath.length !in 1..MAX_FILE_PATH_LENGTH || rawPath.any(Char::isISOControl)) {
                continue
            }
            val path = rawPath.trim()
            val size = file.longOrNull("length") ?: 0L
            val extension = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (extension !in mediaExtensions || size <= MIN_MEDIA_FILE_BYTES) continue
            val name = path.substringAfterLast('/').substringAfterLast('\\')
            if (name.isBlank() || name.length > MAX_FILE_NAME_LENGTH) continue
            val candidate = SelectedFile(id, name, size)
            if (size <= MAX_STREAMABLE_FILE_BYTES) {
                if (bestUnderCap == null || size > bestUnderCap.size) bestUnderCap = candidate
            }
            if (smallest == null || size < smallest.size) smallest = candidate
        }
        return bestUnderCap ?: smallest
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
        .post(body.toRequestBody(JSON_MEDIA_TYPE))
        .build()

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
    private data class SelectedFile(val id: Int, val name: String, val size: Long)

    private companion object {
        val JSON_MEDIA_TYPE = "application/json".toMediaTypeOrNull()
        val INFO_HASH = Regex("""(?i)(?:[a-f0-9]{40}|[a-z2-7]{32})""")
        val DIRECT_BTIH = Regex("""(?i)btih:([a-f0-9]{40}|[a-z2-7]{32})(?:[&#]|$)""")
        val TERMINAL_HTTP_CODES = setOf(400, 401, 403, 405, 410, 422)
        const val BTIH_PREFIX = "urn:btih:"
        const val RESOLVE_TIMEOUT_MS = 95_000L
        const val POLL_INTERVAL_MS = 1_000L
        const val MAX_METADATA_POLLS = 20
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
        const val MIN_MEDIA_FILE_BYTES = 50L * 1024L * 1024L

        // Peste această dimensiune bitrate-ul depășește de regulă ceea ce poate susține un
        // swarm obișnuit, iar redarea devine un șir de re-bufferizări.
        const val MAX_STREAMABLE_FILE_BYTES = 25L * 1024L * 1024L * 1024L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .callTimeout(10, TimeUnit.SECONDS)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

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
 * unde rezultatul devine `Fallback` deși URL-ul de stream era valid.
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

    /** Uses the previously selected player, or remembers the first choice from the system chooser. */
    fun playStream(context: Context, streamUrl: String, title: String, strings: AppStrings) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(streamUrl.toUri(), "video/*")
            addCategory(Intent.CATEGORY_DEFAULT)
            putExtra("title", title)
            putExtra("name", title)
            putExtra("from_start", true)
            putExtra("position", 0L)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        playVideo(context, intent, strings)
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
        try {
            val uri    = url.toUri()
            val intent = Intent(Intent.ACTION_VIEW).apply {
                if (isMagnet) data = uri
                else {
                    setDataAndType(uri, "video/*")
                    addCategory(Intent.CATEGORY_DEFAULT)
                    putExtra("from_start", true)
                }
                putExtra("title", title)
                putExtra("name", title)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }

            if (!isMagnet) {
                playVideo(context, intent, strings)
                return
            }

            // 1. Check for preferred handler (user-selected previously)
            if (launchPreferredApp(context, intent, PreferredPlayerStore.TYPE_MAGNET)) return

            // 2. Show chooser and remember choice. 
            // The chooser will include all installed apps that handle magnets, including TorrServe and TorrServe Matrix.
            context.startActivity(createAppChooser(context, intent, strings.playWith, PreferredPlayerStore.TYPE_MAGNET))
        } catch (_: ActivityNotFoundException) {
            val msg = if (isMagnet) strings.installBitTorrent else strings.installPlayer
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(context, strings.actionUnavailableTitle, Toast.LENGTH_SHORT).show()
        }
    }

    private fun playVideo(context: Context, intent: Intent, strings: AppStrings) {
        // 1. Încearcă player-ul salvat anterior
        if (launchPreferredApp(context, intent, PreferredPlayerStore.TYPE_VIDEO)) return

        // 2. Auto-detectează un player instalat cunoscut
        ExternalPackages.findInstalledVideoPlayer(context, intent)?.let { detected ->
            PreferredPlayerStore.save(context, detected, PreferredPlayerStore.TYPE_VIDEO)
            if (launchPreferredApp(context, intent, PreferredPlayerStore.TYPE_VIDEO)) return
        }

        // 3. Nicio preferință și niciun player cunoscut — arată chooser-ul
        try {
            context.startActivity(createAppChooser(context, intent, strings.playWith, PreferredPlayerStore.TYPE_VIDEO))
        } catch (failure: ActivityNotFoundException) {
            Log.w(TAG, "No external video player is available", failure)
            Toast.makeText(context, strings.installPlayer, Toast.LENGTH_LONG).show()
        } catch (failure: Exception) {
            Log.w(TAG, "Unable to launch an external player", failure)
            Toast.makeText(
                context,
                strings.playerError.format(strings.actionUnavailableTitle),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun launchPreferredApp(context: Context, intent: Intent, type: String): Boolean {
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
            context.startActivity(preferredIntent)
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
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

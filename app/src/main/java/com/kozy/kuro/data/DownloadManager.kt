package com.kozy.kuro.data

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.min

/** A request to download one episode for offline playback (and gallery export when MP4). */
data class DownloadRequest(
    val id: String,
    val animeId: String? = null,
    val title: String? = null,
    val poster: String? = null,
    val episode: Int = 1,
    val audioKey: String = "sub",
    val audioLabel: String = "SUB",
    val server: String? = null,
    val sourceId: String? = null,
    val kind: String = "mp4",
    val direct: String? = null,
    val referer: String? = null,
)

/** Persisted download record. */
data class DownloadTask(
    val id: String,
    val animeId: String? = null,
    val title: String? = null,
    val poster: String? = null,
    val episode: Int = 1,
    val audioKey: String = "sub",
    val audioLabel: String = "SUB",
    val server: String? = null,
    val sourceId: String? = null,
    val kind: String = "mp4",
    val referer: String? = null,
    val direct: String? = null,
    val status: String = DownloadManager.STATUS_QUEUED,
    val progress: Int = 0,
    val file: String? = null,
    val galleryUri: String? = null,
    val galleryName: String? = null,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
)

/**
 * Offline downloads for Kuro.
 *
 *  - MP4 sources are downloaded into app-private storage (for offline playback)
 *    and then exported to the system gallery under `Movies/Kuro` (MediaStore),
 *    so they show up in the Gallery / Files apps.
 *  - HLS sources (master playlist + key + segments, AES-128 + fMP4 aware) are
 *    saved as a local `index.m3u8` for offline playback inside Kuro.
 */
object DownloadManager {

    const val STATUS_QUEUED = "queued"
    const val STATUS_DOWNLOADING = "downloading"
    const val STATUS_COMPLETED = "completed"
    const val STATUS_FAILED = "failed"

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private var appContext: Context? = null
    private var prefs: SharedPreferences? = null

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val ctx = context.applicationContext
        appContext = ctx
        val sp = ctx.getSharedPreferences("kuro_downloads", Context.MODE_PRIVATE)
        prefs = sp
        val loaded = try {
            val json = sp.getString("tasks", null) ?: "[]"
            gson.fromJson<List<DownloadTask>>(json, object : TypeToken<List<DownloadTask>>() {}.type)
                ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
        _tasks.value = loaded.map {
            if (it.status == STATUS_QUEUED || it.status == STATUS_DOWNLOADING) {
                it.copy(status = STATUS_FAILED, error = "Interrupted")
            } else it
        }
    }

    /** Stable task id for (anime, episode, audio language). */
    fun taskId(animeId: String, episode: Int, audioKey: String): String {
        val raw = "${animeId}_e${episode}_${audioKey.replace(':', '-')}"
        return raw.replace(Regex("[^A-Za-z0-9_\\-]"), "_").take(100)
    }

    fun get(id: String): DownloadTask? = _tasks.value.firstOrNull { it.id == id }

    fun forEpisode(animeId: String, episode: Int, audioKey: String): DownloadTask? =
        get(taskId(animeId, episode, audioKey))

    fun enqueue(context: Context, request: DownloadRequest) {
        init(context)
        if (jobs.containsKey(request.id)) return
        if (get(request.id)?.status == STATUS_COMPLETED) return
        if (request.direct.isNullOrBlank()) return
        upsert(
            DownloadTask(
                id = request.id,
                animeId = request.animeId,
                title = request.title,
                poster = request.poster,
                episode = request.episode,
                audioKey = request.audioKey,
                audioLabel = request.audioLabel,
                server = request.server,
                sourceId = request.sourceId,
                kind = request.kind,
                referer = request.referer,
                direct = request.direct,
                status = STATUS_QUEUED,
                progress = 0,
            )
        )
        val job = scope.launch { runDownload(request) }
        jobs[request.id] = job
    }

    /** Cancel an in-flight download and remove its partial files + record. */
    fun cancel(context: Context, id: String) {
        init(context)
        jobs.remove(id)?.cancel()
        val ctx = appContext ?: context.applicationContext
        try {
            taskDir(ctx, id).deleteRecursively()
        } catch (_: Throwable) {
        }
        synchronized(this) {
            _tasks.value = _tasks.value.filterNot { it.id == id }
            persistLocked(_tasks.value)
        }
    }

    /** Delete a completed/failed download, its private files and its gallery copy. */
    fun delete(context: Context, id: String) {
        init(context)
        val task = get(id)
        if (task?.galleryUri != null) {
            try {
                context.applicationContext.contentResolver.delete(Uri.parse(task.galleryUri), null, null)
            } catch (_: Throwable) {
            }
        }
        cancel(context, id)
    }

    // ------------------------------------------------------------ internals

    private fun upsert(task: DownloadTask) {
        synchronized(this) {
            val current = _tasks.value.toMutableList()
            val idx = current.indexOfFirst { it.id == task.id }
            if (idx >= 0) current[idx] = task else current.add(0, task)
            _tasks.value = current
            persistLocked(current)
        }
    }

    private fun updateTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        synchronized(this) {
            val current = _tasks.value
            val idx = current.indexOfFirst { it.id == id }
            if (idx < 0) return
            val old = current[idx]
            val new = transform(old)
            val updated = current.toMutableList()
            updated[idx] = new
            _tasks.value = updated
            if (new.status != STATUS_DOWNLOADING || old.progress / 5 != new.progress / 5) {
                persistLocked(updated)
            }
        }
    }

    private fun persistLocked(list: List<DownloadTask>) {
        try {
            prefs?.edit()?.putString("tasks", gson.toJson(list))?.apply()
        } catch (_: Throwable) {
        }
    }

    private fun taskDir(context: Context, id: String): File =
        File(File(context.applicationContext.filesDir, "downloads"), id)

    private suspend fun runDownload(request: DownloadRequest) {
        val ctx = appContext ?: return
        val dir = taskDir(ctx, request.id)
        var lastProgressAt = 0L
        try {
            if (dir.exists()) dir.listFiles()?.forEach { it.delete() }
            dir.mkdirs()
            updateTask(request.id) {
                it.copy(status = STATUS_DOWNLOADING, progress = 0, error = null, file = null)
            }
            val headers = buildMap {
                if (!request.referer.isNullOrBlank()) put("Referer", request.referer!!)
            }
            val direct = request.direct ?: throw IOException("No direct stream URL")

            val first = fetchWithRetry(direct, headers)
            val firstUrl = first.request.url.toString()
            val body = first.body ?: run {
                first.close()
                throw IOException("Empty response")
            }

            // Peek at most 64 bytes so progressive MP4 downloads are never
            // buffered into memory just to detect HLS playlists.
            var head = ""
            try {
                val source = body.source()
                source.request(64)
                val count = min(64L, source.buffer.size)
                head = source.buffer.clone().readByteArray(count).toString(Charsets.UTF_8)
            } catch (_: Throwable) {
            }
            val isPlaylist = firstUrl.contains(".m3u8", true) ||
                body.contentType()?.toString()?.contains("mpegurl", true) == true ||
                head.trimStart().startsWith("#EXTM3U")

            if (!isPlaylist) {
                val out = File(dir, "video.mp4")
                val total = body.contentLength()
                var written = 0L
                first.use { resp ->
                    val stream = resp.body?.byteStream() ?: throw IOException("Empty video body")
                    stream.use { input ->
                        FileOutputStream(out).use { output ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                written += read
                                if (total > 0) {
                                    val now = System.currentTimeMillis()
                                    if (now - lastProgressAt > 250) {
                                        lastProgressAt = now
                                        val pct = ((written * 100) / total).toInt().coerceIn(1, 99)
                                        updateTask(request.id) { it.copy(progress = pct) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (out.length() <= 0L) throw IOException("Downloaded file is empty")

                // Export a copy to the gallery (Movies/Kuro) so it's visible in Gallery.
                val safeTitle = safeFileName(request.title.orEmpty().ifBlank { "Kuro" })
                val audioTag = request.audioLabel.replace(Regex("[^A-Za-z0-9]+"), " ").trim().ifBlank { "SUB" }
                val displayName = "$safeTitle - EP ${request.episode} [$audioTag].mp4"
                var galleryUri: String? = null
                try {
                    galleryUri = exportToGallery(ctx, out, displayName)
                } catch (_: Throwable) {
                    galleryUri = null
                }

                updateTask(request.id) {
                    it.copy(
                        status = STATUS_COMPLETED,
                        progress = 100,
                        file = out.absolutePath,
                        galleryUri = galleryUri,
                        galleryName = if (galleryUri != null) displayName else null,
                        completedAt = System.currentTimeMillis(),
                    )
                }
                return
            }

            val text = body.string()
            first.close()
            if (!text.trimStart().startsWith("#EXTM3U")) {
                throw IOException("Server did not return a valid HLS playlist")
            }

            var mediaUrl = firstUrl
            var mediaPlaylist = text
            if (text.contains("#EXT-X-STREAM-INF")) {
                val variant = selectBestVariant(text, firstUrl)
                    ?: throw IOException("No playable variant in master playlist")
                val resp = fetchWithRetry(variant.url, headers)
                mediaUrl = resp.request.url.toString()
                mediaPlaylist = resp.use { it.body?.string().orEmpty() }
                if (mediaPlaylist.isBlank()) throw IOException("Empty variant playlist")
            }

            val lines = mediaPlaylist.lines()
            val segmentCount = lines.count {
                val l = it.trim()
                l.isNotEmpty() && !l.startsWith("#")
            }
            if (segmentCount == 0) throw IOException("Playlist has no segments")

            var doneSegments = 0
            var keyIndex = 0
            var mapIndex = 0
            var segIndex = 0
            val outLines = ArrayList<String>(lines.size)
            for (raw in lines) {
                val line = raw.trim()
                when {
                    line.isEmpty() -> outLines.add("")
                    line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-SESSION-KEY:") -> {
                        val attrs = parseAttributes(line.substringAfter(':'))
                        if (attrs["METHOD"] == "AES-128" && !attrs["URI"].isNullOrBlank()) {
                            val idx = keyIndex++
                            val keyName = "key_$idx.key"
                            val keyUrl = resolveUrl(mediaUrl, attrs["URI"]!!)
                            val keyResp = fetchWithRetry(keyUrl, headers)
                            keyResp.use { k ->
                                File(dir, keyName).writeBytes(k.body?.bytes() ?: ByteArray(0))
                            }
                            outLines.add(replaceUriAttribute(line, keyName))
                        } else {
                            outLines.add(line)
                        }
                    }
                    line.startsWith("#EXT-X-MAP:") -> {
                        val attrs = parseAttributes(line.substringAfter(':'))
                        val uri = attrs["URI"]
                        if (!uri.isNullOrBlank()) {
                            val idx = mapIndex++
                            val mapName = "init_$idx.mp4"
                            val mapUrl = resolveUrl(mediaUrl, uri)
                            val mapResp = fetchWithRetry(mapUrl, headers)
                            mapResp.use { m ->
                                File(dir, mapName).writeBytes(m.body?.bytes() ?: ByteArray(0))
                            }
                            outLines.add(replaceUriAttribute(line, mapName))
                        } else {
                            outLines.add(line)
                        }
                    }
                    line.startsWith("#") -> outLines.add(line)
                    else -> {
                        val segUrl = resolveUrl(mediaUrl, line)
                        val idx = segIndex++
                        val segName = "seg_" + String.format("%05d", idx) + "." + segmentExtension(segUrl)
                        val segResp = fetchWithRetry(segUrl, headers)
                        segResp.use { s ->
                            val stream = s.body?.byteStream() ?: throw IOException("Empty segment")
                            stream.use { input ->
                                FileOutputStream(File(dir, segName)).use { output ->
                                    input.copyTo(output, 64 * 1024)
                                }
                            }
                        }
                        outLines.add(segName)
                        doneSegments++
                        val progress = ((doneSegments * 100) / segmentCount).coerceIn(1, 99)
                        updateTask(request.id) { it.copy(progress = progress) }
                    }
                }
            }

            val outPlaylist = File(dir, "index.m3u8")
            outPlaylist.writeText(outLines.joinToString("\n"))
            updateTask(request.id) {
                it.copy(
                    status = STATUS_COMPLETED,
                    progress = 100,
                    file = outPlaylist.absolutePath,
                    completedAt = System.currentTimeMillis(),
                )
            }
        } catch (e: CancellationException) {
            try {
                dir.deleteRecursively()
            } catch (_: Throwable) {
            }
            throw e
        } catch (e: Throwable) {
            if (get(request.id) != null) {
                updateTask(request.id) {
                    it.copy(
                        status = STATUS_FAILED,
                        error = e.message ?: e.javaClass.simpleName,
                    )
                }
            } else {
                try {
                    dir.deleteRecursively()
                } catch (_: Throwable) {
                }
            }
        } finally {
            jobs.remove(request.id)
        }
    }

    private fun safeFileName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_\\- ]"), "_").replace(Regex("\\s+"), " ").trim().take(60).ifBlank { "Kuro" }

    /**
     * Copies [file] into the system video collection under `Movies/Kuro`.
     * Returns the MediaStore content URI (as string) on success, null otherwise.
     */
    private fun exportToGallery(context: Context, file: File, displayName: String): String? {
        val resolver = context.applicationContext.contentResolver
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Kuro")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = resolver.insert(collection, values) ?: return null
                val ok = try {
                    resolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { input -> input.copyTo(out, 128 * 1024) }
                        true
                    } ?: false
                } catch (_: Throwable) {
                    resolver.delete(uri, null, null)
                    false
                }
                if (!ok) {
                    resolver.delete(uri, null, null)
                    return null
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri.toString()
            } else {
                @Suppress("DEPRECATION")
                val moviesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                val dir = File(moviesDir, "Kuro")
                if (!dir.exists() && !dir.mkdirs()) return null
                val target = File(dir, displayName)
                file.inputStream().use { input ->
                    FileOutputStream(target).use { out -> input.copyTo(out, 128 * 1024) }
                }
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    @Suppress("DEPRECATION")
                    put(MediaStore.Video.Media.DATA, target.absolutePath)
                }
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                uri?.toString() ?: target.absolutePath
            }
        } catch (_: SecurityException) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchWithRetry(url: String, headers: Map<String, String>): Response {
        var last: Throwable? = null
        for (attempt in 0 until 3) {
            try {
                val response = fetchOnce(url, headers)
                if (response.isSuccessful) return response
                val code = response.code
                response.close()
                val err = IOException("HTTP $code for $url")
                if (code in 400..499) throw err
                last = err
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                last = e
            }
            if (attempt < 2) delay(350L * (attempt + 1))
        }
        throw last ?: IOException("Request failed: $url")
    }

    private suspend fun fetchOnce(url: String, headers: Map<String, String>): Response =
        suspendCancellableCoroutine { cont ->
            val builder = Request.Builder().url(url).header("User-Agent", UA)
            headers.forEach { (key, value) -> builder.header(key, value) }
            val call = client.newCall(builder.build())
            cont.invokeOnCancellation {
                try {
                    call.cancel()
                } catch (_: Throwable) {
                }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) cont.resumeWith(Result.success(response))
                    else response.close()
                }
            })
        }

    // ------------------------------------------------------- playlist utils

    data class HlsVariant(val url: String, val bandwidth: Long, val height: Int)

    internal fun parseVariants(playlist: String, baseUrl: String): List<HlsVariant> {
        val out = mutableListOf<HlsVariant>()
        var pending: Map<String, String>? = null
        for (raw in playlist.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-STREAM-INF:") -> {
                    pending = parseAttributes(line.substringAfter(':'))
                }
                line.isNotEmpty() && !line.startsWith("#") && pending != null -> {
                    val attrs = pending
                    val bandwidth = attrs["BANDWIDTH"]?.toLongOrNull() ?: 0L
                    val height = attrs["RESOLUTION"]
                        ?.substringAfter('x', "")
                        ?.toIntOrNull() ?: 0
                    out.add(HlsVariant(resolveUrl(baseUrl, line), bandwidth, height))
                    pending = null
                }
            }
        }
        return out
    }

    internal fun selectBestVariant(playlist: String, baseUrl: String): HlsVariant? =
        parseVariants(playlist, baseUrl)
            .sortedWith(
                compareByDescending<HlsVariant> { it.height }
                    .thenByDescending { it.bandwidth }
            )
            .firstOrNull()

    internal fun parseAttributes(input: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < input.length) {
            while (i < input.length && (input[i] == ',' || input[i] == ' ')) i++
            if (i >= input.length) break
            val eq = input.indexOf('=', i)
            if (eq < 0) break
            val key = input.substring(i, eq).trim()
            i = eq + 1
            val value: String
            if (i < input.length && input[i] == '"') {
                val end = input.indexOf('"', i + 1)
                value = if (end < 0) input.substring(i + 1) else input.substring(i + 1, end)
                i = if (end < 0) input.length else end + 1
            } else {
                val comma = input.indexOf(',', i)
                value = if (comma < 0) input.substring(i) else input.substring(i, comma)
                i = if (comma < 0) input.length else comma + 1
            }
            out[key] = value.trim()
        }
        return out
    }

    internal fun replaceUriAttribute(line: String, replacement: String): String {
        val marker = "URI=\""
        val idx = line.indexOf(marker)
        if (idx < 0) return line
        val start = idx + marker.length
        val end = line.indexOf('"', start)
        if (end < 0) return line
        return line.substring(0, start) + replacement + line.substring(end)
    }

    internal fun resolveUrl(base: String, ref: String): String {
        val target = ref.trim()
        if (target.startsWith("http://") || target.startsWith("https://")) return target
        return try {
            URI(base).resolve(target).toString()
        } catch (_: Throwable) {
            if (target.startsWith("/")) {
                try {
                    val u = URI(base)
                    "${u.scheme}://${u.authority}$target"
                } catch (_: Throwable) {
                    target
                }
            } else {
                base.substringBefore('?').substringBeforeLast('/') + "/" + target
            }
        }
    }

    internal fun segmentExtension(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val name = path.substringAfterLast('/')
        if (!name.contains('.')) return "ts"
        val ext = name.substringAfterLast('.').lowercase()
        return if (ext.length in 1..5 && ext.all { it.isLetterOrDigit() }) ext else "ts"
    }
}

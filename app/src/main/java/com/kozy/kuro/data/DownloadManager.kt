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
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.min

/** A subtitle file saved next to an offline download. */
data class LocalSubtitle(
    val label: String = "",
    val lang: String = "en",
    val path: String = "",
) : java.io.Serializable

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
    val subtitles: List<SubtitleTrack> = emptyList(),
    /** Keep an existing `.part` file and resume it with HTTP Range requests. */
    val resume: Boolean = false,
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
    // Nullable so records persisted by older versions (missing these keys) stay readable.
    val subtitles: List<SubtitleTrack>? = null,
    val localSubtitles: List<LocalSubtitle>? = null,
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

    // Shares the app's connection pool/dispatcher, with longer timeouts for
    // large file transfers.
    private val client: OkHttpClient = KuroHttp.client.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    /** Set once a task list has been persisted/mutated, so a slow load can't overwrite it. */
    private var tasksDirty = false

    /**
     * Reads the saved download list off the main thread: parsing the tasks JSON
     * on app start delayed the first frame for users with many downloads.
     */
    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val ctx = context.applicationContext
        appContext = ctx
        val sp = ctx.getSharedPreferences("kuro_downloads", Context.MODE_PRIVATE)
        prefs = sp
        scope.launch {
            val loaded = try {
                val json = sp.getString("tasks", null) ?: "[]"
                gson.fromJson<List<DownloadTask>>(json, object : TypeToken<List<DownloadTask>>() {}.type)
                    ?: emptyList()
            } catch (_: Throwable) {
                emptyList()
            }
            synchronized(this@DownloadManager) {
                if (tasksDirty) return@synchronized
                _tasks.value = loaded.map {
                    if (it.status == STATUS_QUEUED || it.status == STATUS_DOWNLOADING) {
                        it.copy(status = STATUS_FAILED, error = "Interrupted")
                    } else it
                }
            }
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
                subtitles = request.subtitles,
                localSubtitles = emptyList(),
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
        tasksDirty = true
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
        var lastProgressPct = -1
        fun reportProgress(pct: Int) {
            val clamped = pct.coerceIn(1, 99)
            if (clamped == lastProgressPct) return
            lastProgressPct = clamped
            updateTask(request.id) { it.copy(progress = clamped) }
        }
        try {
            val resuming = request.resume && request.kind.equals("mp4", ignoreCase = true) &&
                File(dir, "video.mp4.part").let { it.exists() && it.length() > 0L }
            val previousProgress = get(request.id)?.progress ?: 0
            if (dir.exists()) {
                dir.listFiles()?.forEach { f ->
                    if (resuming && f.name == "video.mp4.part") return@forEach
                    f.deleteRecursively()
                }
            }
            dir.mkdirs()
            updateTask(request.id) {
                it.copy(
                    status = STATUS_DOWNLOADING,
                    progress = if (resuming) previousProgress.coerceIn(1, 99) else 0,
                    error = null,
                    file = null,
                    localSubtitles = emptyList(),
                )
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
                // Large progressive MP4s live on CDNs that regularly drop long
                // connections (ECONNABORTED / "Software caused connection abort").
                // Keep the partial file and resume with HTTP Range requests until
                // the response is complete.
                downloadProgressiveMp4(first, directUrl = direct, headers = headers, out = out, resume = request.resume) { written, total ->
                    if (total > 0) {
                        val now = System.currentTimeMillis()
                        if (now - lastProgressAt > 250) {
                            lastProgressAt = now
                            reportProgress(((written * 100) / total).toInt())
                        }
                    }
                }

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

                val localSubs = downloadSubtitles(dir, request.subtitles, headers)
                updateTask(request.id) {
                    it.copy(
                        status = STATUS_COMPLETED,
                        progress = 100,
                        file = out.absolutePath,
                        galleryUri = galleryUri,
                        galleryName = if (galleryUri != null) displayName else null,
                        completedAt = System.currentTimeMillis(),
                        localSubtitles = localSubs,
                    )
                }
                return
            }

            val text = body.string()
            first.close()
            if (!text.trimStart().startsWith("#EXTM3U")) {
                throw IOException("Server did not return a valid HLS playlist")
            }

            if (text.contains("#EXT-X-STREAM-INF")) {
                val variant = selectBestVariant(text, firstUrl)
                    ?: throw IOException("No playable variant in master playlist")
                val resp = fetchWithRetry(variant.url, headers)
                val variantUrl = resp.request.url.toString()
                val variantPlaylist = resp.use { it.body?.string().orEmpty() }
                if (variantPlaylist.isBlank()) throw IOException("Empty variant playlist")
                val audio = pickAudioRendition(
                    text,
                    firstUrl,
                    variant.audioGroup,
                    AudioMode.languageOfKey(request.audioKey),
                )
                if (audio != null) {
                    val audioResp = fetchWithRetry(audio.uri, headers)
                    val audioUrl = audioResp.request.url.toString()
                    val audioPlaylist = audioResp.use { it.body?.string().orEmpty() }
                    if (audioPlaylist.isBlank()) throw IOException("Empty audio playlist")

                    // HLS master playlists often keep audio in a separate EXT-X-MEDIA
                    // rendition (video-only variant segments). Save both playlists and
                    // write a local master playlist so offline playback keeps the audio.
                    downloadMediaPlaylist(variantPlaylist, variantUrl, File(dir, "video"), headers) { pct ->
                        reportProgress((pct * 0.85).toInt())
                    }
                    downloadMediaPlaylist(audioPlaylist, audioUrl, File(dir, "audio"), headers) { pct ->
                        reportProgress((85 + pct * 0.15).toInt())
                    }
                    File(dir, "index.m3u8").writeText(
                        localMasterPlaylist(text, firstUrl, variant.url, audio),
                    )
                } else {
                    downloadMediaPlaylist(variantPlaylist, variantUrl, dir, headers) { pct ->
                        reportProgress(pct)
                    }
                }
            } else {
                downloadMediaPlaylist(text, firstUrl, dir, headers) { pct ->
                    reportProgress(pct)
                }
            }

            val outPlaylist = File(dir, "index.m3u8")
            if (!outPlaylist.exists()) throw IOException("Failed to write offline playlist")
            val localSubs = downloadSubtitles(dir, request.subtitles, headers)
            updateTask(request.id) {
                it.copy(
                    status = STATUS_COMPLETED,
                    progress = 100,
                    file = outPlaylist.absolutePath,
                    localSubtitles = localSubs,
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
                        error = friendlyError(e),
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

    /**
     * Downloads one HLS media playlist (segments, AES-128 keys, fMP4 init maps)
     * into [outDir] and writes a rewritten `index.m3u8` that only references
     * local files. Progress is reported as 1..100 for this playlist.
     */
    private suspend fun downloadMediaPlaylist(
        playlist: String,
        mediaUrl: String,
        outDir: File,
        headers: Map<String, String>,
        onProgress: (Int) -> Unit,
    ) {
        val lines = playlist.lines()
        val segmentCount = lines.count {
            val l = it.trim()
            l.isNotEmpty() && !l.startsWith("#")
        }
        if (segmentCount == 0) throw IOException("Playlist has no segments")
        if (!outDir.exists()) outDir.mkdirs()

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
                            File(outDir, keyName).writeBytes(k.body?.bytes() ?: ByteArray(0))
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
                            File(outDir, mapName).writeBytes(m.body?.bytes() ?: ByteArray(0))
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
                    val segName = "seg_" + String.format(Locale.US, "%05d", idx) + "." + segmentExtension(segUrl)
                    val segResp = fetchWithRetry(segUrl, headers)
                    segResp.use { s ->
                        val stream = s.body?.byteStream() ?: throw IOException("Empty segment")
                        stream.use { input ->
                            FileOutputStream(File(outDir, segName)).use { output ->
                                input.copyTo(output, 64 * 1024)
                            }
                        }
                    }
                    outLines.add(segName)
                    doneSegments++
                    onProgress(((doneSegments * 100) / segmentCount).coerceIn(1, 100))
                }
            }
        }
        File(outDir, "index.m3u8").writeText(outLines.joinToString("\n"))
    }

    /**
     * Saves every subtitle track that ExoPlayer can play offline. WebVTT and
     * SubRip are stored as-is; ASS/SSA scripts are converted to SRT. Tracks
     * that fail to download or use an unsupported format are skipped.
     */
    private suspend fun downloadSubtitles(
        dir: File,
        tracks: List<SubtitleTrack>,
        headers: Map<String, String>,
    ): List<LocalSubtitle> {
        if (tracks.isEmpty()) return emptyList()
        val subDir = File(dir, "subtitles")
        if (!subDir.exists()) subDir.mkdirs()
        val out = ArrayList<LocalSubtitle>()
        val seenUrls = HashSet<String>()
        var index = 0
        for (track in tracks) {
            val url = track.url.trim()
            if (url.isEmpty()) continue
            if (!seenUrls.add(url)) continue
            // Some providers list sprite/thumbnail VTT files as subtitles; skip them.
            if (url.contains("thumbnail", ignoreCase = true)) continue
            if (track.label.trim().equals("unknown", ignoreCase = true)) continue
            try {
                val resp = fetchWithRetry(url, headers)
                val bytes = resp.use { it.body?.bytes() ?: ByteArray(0) }
                if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) continue
                val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
                val trimmed = text.trimStart()
                val ext: String
                val content: String
                when {
                    trimmed.startsWith("WEBVTT", ignoreCase = true) -> {
                        ext = "vtt"
                        content = text
                    }
                    SubtitleConverter.looksLikeAss(trimmed) -> {
                        val srt = SubtitleConverter.assToSrt(text) ?: continue
                        ext = "srt"
                        content = srt
                    }
                    trimmed.contains("-->") -> {
                        ext = "srt"
                        content = text
                    }
                    else -> continue
                }
                val label = track.label.ifBlank { track.lang.ifBlank { "Subtitles ${index + 1}" } }
                val safe = safeFileName(label).replace(' ', '_').ifBlank { "track" }.take(28)
                val file = File(subDir, "sub_${index}_$safe.$ext")
                file.writeText(content)
                val lang = SubtitleConverter.languageCode(track.lang)
                out.add(LocalSubtitle(label = label, lang = lang, path = file.absolutePath))
                index++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Skip broken subtitle tracks; the media download should still succeed.
            }
        }
        return out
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

    /**
     * Streams a progressive MP4 into [out], resuming from the partial `.part`
     * file with `Range` requests when the connection drops. [initial] is the
     * already-opened first response from the playlist sniffing step. Gives up
     * only after several consecutive attempts without progress.
     */
    private suspend fun downloadProgressiveMp4(
        initial: Response,
        directUrl: String,
        headers: Map<String, String>,
        out: File,
        resume: Boolean = false,
        onProgress: (written: Long, total: Long) -> Unit,
    ) {
        val part = File(out.parentFile, out.name + ".part")
        val resumeExisting = resume && part.exists() && part.length() > 0L
        if (!resumeExisting && part.exists()) part.delete()
        out.delete()
        var written = if (resumeExisting) part.length() else 0L
        var total = -1L
        var response: Response? = if (resumeExisting) {
            // The sniffing request had no Range header; reopen with Range so we resume.
            try {
                initial.close()
            } catch (_: Throwable) {
            }
            null
        } else {
            initial
        }
        var attempt = 0
        var bestWritten = 0L
        var stalled = 0
        var lastError: Throwable? = null
        val maxStalled = 6
        val maxAttempts = 30

        while (attempt < maxAttempts && stalled < maxStalled) {
            try {
                val resp = response ?: run {
                    val builder = Request.Builder()
                        .url(directUrl)
                        .header("User-Agent", UA)
                        .header("Accept-Encoding", "identity")
                    headers.forEach { (key, value) -> builder.header(key, value) }
                    if (written > 0L) builder.header("Range", "bytes=$written-")
                    fetchOnce(builder.build())
                }
                response = null
                val code = resp.code
                if (code == 416 && written > 0L) {
                    val rangeTotal = parseContentRange(resp.header("Content-Range"))?.second ?: -1L
                    resp.close()
                    if (rangeTotal > 0L && written == rangeTotal) {
                        // Already have every byte from an earlier attempt.
                        finishPart(part, out)
                        return
                    }
                    // Range not satisfiable but we don't have the whole file: start over.
                    written = 0L
                    total = -1L
                    FileOutputStream(part, false).close()
                    stalled++
                    delay(backoffMs(stalled))
                    continue
                }
                if (code != 200 && code != 206) {
                    resp.close()
                    throw IOException("HTTP $code")
                }

                if (written > 0L && code == 200) {
                    // Server ignored the Range header; restart from byte 0.
                    written = 0L
                    total = -1L
                    FileOutputStream(part, false).close()
                }
                val body = resp.body ?: run {
                    resp.close()
                    throw IOException("Empty video body")
                }
                val contentLength = body.contentLength()
                val range = if (code == 206) parseContentRange(resp.header("Content-Range")) else null
                if (code == 206 && range != null && range.first != written) {
                    resp.close()
                    written = 0L
                    total = -1L
                    FileOutputStream(part, false).close()
                    throw IOException("Unexpected range start ${range.first}")
                }
                if (code == 206) {
                    val start = range?.first ?: written
                    total = range?.second?.takeIf { it > 0L }
                        ?: if (contentLength > 0L) start + contentLength else -1L
                } else {
                    total = contentLength
                }
                onProgress(written, total)

                try {
                    val input = body.byteStream()
                    FileOutputStream(part, written > 0L).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            written += read
                            onProgress(written, total)
                        }
                    }
                } finally {
                    resp.close()
                }

                if (total > 0L && written < total) {
                    throw IOException("Connection closed early at $written/$total bytes")
                }
                if (part.length() <= 0L) throw IOException("Downloaded file is empty")
                finishPart(part, out)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                response?.close()
                response = null
                attempt++
                // Trust what actually reached disk after a mid-stream failure.
                written = if (part.exists()) part.length() else 0L
                if (written > bestWritten) {
                    bestWritten = written
                    stalled = 0
                } else {
                    stalled++
                }
                if (attempt < maxAttempts && stalled < maxStalled) {
                    delay(backoffMs(attempt))
                }
            }
        }
        val detail = lastError?.message?.takeIf { it.isNotBlank() }
        throw IOException(
            if (stalled >= maxStalled) "Connection lost at $written/$total bytes"
            else detail ?: "Download failed after $attempt attempts",
            lastError,
        )
    }

    private fun finishPart(part: File, out: File) {
        if (out.exists()) out.delete()
        if (!part.renameTo(out)) {
            part.inputStream().use { input ->
                FileOutputStream(out).use { output -> input.copyTo(output, 128 * 1024) }
            }
            part.delete()
        }
    }

    private fun backoffMs(attempt: Int): Long =
        min(4000L, 400L * (1L shl min(attempt, 4)))

    /** Parses `Content-Range: bytes 0-1023/902545140` into start/total. */
    internal fun parseContentRange(header: String?): Pair<Long, Long>? {
        val raw = header?.trim().orEmpty()
        if (!raw.startsWith("bytes ", ignoreCase = true)) return null
        val spec = raw.substringAfter(' ').trim()
        val rangePart = spec.substringBefore('/').trim()
        val totalPart = spec.substringAfter('/', "").trim()
        val start = if (rangePart == "*") {
            -1L
        } else {
            rangePart.substringBefore('-').trim().toLongOrNull() ?: return null
        }
        val total = totalPart.toLongOrNull() ?: -1L
        return start to total
    }

    private fun friendlyError(e: Throwable): String {
        val raw = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        val lower = raw.lowercase(Locale.US)
        val connectionProblem = listOf(
            "software caused connection abort",
            "connection reset",
            "connection closed",
            "connection lost",
            "broken pipe",
            "unexpected end of stream",
            "timeout",
            "timed out",
            "failed to connect",
            "network is unreachable",
            "no route to host",
            "unexpected range start",
        ).any { it in lower }
        return if (connectionProblem) "Connection lost — tap retry to resume" else raw
    }

    private suspend fun fetchWithRetry(url: String, headers: Map<String, String>): Response {
        var last: Throwable? = null
        val attempts = 5
        for (attempt in 0 until attempts) {
            try {
                val response = fetchOnce(url, headers)
                if (response.isSuccessful) return response
                val code = response.code
                response.close()
                val err = IOException("HTTP $code for $url")
                val retryable = code == 408 || code == 429 || code in 500..599
                if (code in 400..499 && !retryable) throw err
                last = err
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                last = e
            }
            if (attempt < attempts - 1) delay(backoffMs(attempt + 1))
        }
        throw last ?: IOException("Request failed: $url")
    }

    private suspend fun fetchOnce(url: String, headers: Map<String, String>): Response {
        val builder = Request.Builder().url(url).header("User-Agent", UA)
        headers.forEach { (key, value) -> builder.header(key, value) }
        return fetchOnce(builder.build())
    }

    private suspend fun fetchOnce(request: Request): Response =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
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

    data class HlsVariant(
        val url: String,
        val bandwidth: Long,
        val height: Int,
        val audioGroup: String = "",
    )

    /** A separate audio rendition declared with `#EXT-X-MEDIA:TYPE=AUDIO`. */
    data class HlsAudioRendition(
        val groupId: String,
        val uri: String,
        val default: Boolean,
        val rawLine: String,
        val language: String = "",
        val name: String = "",
    )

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
                    out.add(
                        HlsVariant(
                            url = resolveUrl(baseUrl, line),
                            bandwidth = bandwidth,
                            height = height,
                            audioGroup = attrs["AUDIO"].orEmpty(),
                        )
                    )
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

    internal fun parseAudioRenditions(playlist: String, baseUrl: String): List<HlsAudioRendition> {
        val out = mutableListOf<HlsAudioRendition>()
        for (raw in playlist.lines()) {
            val line = raw.trim()
            if (!line.startsWith("#EXT-X-MEDIA:")) continue
            val attrs = parseAttributes(line.substringAfter(':'))
            if (!attrs["TYPE"].equals("AUDIO", ignoreCase = true)) continue
            val uri = attrs["URI"]?.takeIf { it.isNotBlank() } ?: continue
            out.add(
                HlsAudioRendition(
                    groupId = attrs["GROUP-ID"].orEmpty(),
                    uri = resolveUrl(baseUrl, uri),
                    default = attrs["DEFAULT"].equals("YES", ignoreCase = true),
                    rawLine = line,
                    language = attrs["LANGUAGE"].orEmpty(),
                    name = attrs["NAME"].orEmpty(),
                )
            )
        }
        return out
    }

    /**
     * Picks the audio rendition matching [preferredLanguage] (when supplied and
     * present), otherwise the default rendition for [audioGroup], falling back
     * to the first one.
     */
    internal fun pickAudioRendition(
        playlist: String,
        baseUrl: String,
        audioGroup: String,
        preferredLanguage: String? = null,
    ): HlsAudioRendition? {
        val all = parseAudioRenditions(playlist, baseUrl)
        if (all.isEmpty()) return null
        val scoped = if (audioGroup.isBlank()) all else all.filter { it.groupId == audioGroup }
        val pool = scoped.ifEmpty { all }
        if (!preferredLanguage.isNullOrBlank()) {
            val wanted = AudioMode.normalizeLanguage(preferredLanguage)
            val match = pool.firstOrNull { rendition ->
                AudioMode.normalizeLanguage(rendition.language) == wanted ||
                    AudioMode.normalizeLanguage(rendition.name) == wanted
            }
            if (match != null) return match
        }
        return pool.firstOrNull { it.default } ?: pool.firstOrNull()
    }

    /**
     * Builds a local master playlist that points at the downloaded `video/` and
     * `audio/` media playlists, keeping the original codec/audio-group metadata.
     */
    internal fun localMasterPlaylist(
        originalMaster: String,
        baseUrl: String,
        variantUrl: String,
        audio: HlsAudioRendition,
    ): String {
        var pendingInf: String? = null
        var chosenInf: String? = null
        for (raw in originalMaster.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-STREAM-INF:") -> pendingInf = line
                line.isNotEmpty() && !line.startsWith("#") && pendingInf != null -> {
                    if (resolveUrl(baseUrl, line) == variantUrl) chosenInf = pendingInf
                    pendingInf = null
                }
            }
        }
        return buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            appendLine(replaceUriAttribute(audio.rawLine, "audio/index.m3u8"))
            appendLine(chosenInf ?: "#EXT-X-STREAM-INF:BANDWIDTH=1")
            appendLine("video/index.m3u8")
        }
    }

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

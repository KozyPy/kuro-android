package com.kozy.kuro.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * In-app updater for KURO.
 *
 * Checks the public GitHub Releases feed for a newer release, downloads the
 * release-signed APK and hands it to the system installer. Android installs it
 * in place over the existing app (same package + signing key), so the user's
 * watchlist, downloads, progress and settings are preserved.
 */
object Updater {

    const val REPO = "KozyPy/kuro-android"
    const val RELEASES_API = "https://api.github.com/repos/$REPO/releases/latest"
    const val BACKEND_UPDATE_API = "${ApiClient.BASE_URL}/api/update"
    const val FALLBACK_RELEASE_URL = "https://github.com/$REPO/releases/latest"

    private const val UPDATE_PREFS = "kuro_update"
    private const val KEY_SKIPPED = "skipped_version"
    private const val KEY_LAST_CHECK = "last_check_ms"

    data class UpdateInfo(
        val versionName: String,
        val tagName: String,
        val apkUrl: String,
        val sizeBytes: Long,
        val releaseUrl: String = FALLBACK_RELEASE_URL,
        val mandatory: Boolean = true,
    )

    // Shares the app's connection pool/dispatcher. No overall call timeout:
    // the whole APK download can take longer than a minute on slow networks.
    private val client = KuroHttp.client.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    // ------------------------------------------------------------ local state

    fun installedVersionName(context: Context): String {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (_: Throwable) {
            "1.0.0"
        }
    }

    fun skippedVersion(context: Context): String? =
        context.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE).getString(KEY_SKIPPED, null)

    fun skipVersion(context: Context, versionName: String) {
        context.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_SKIPPED, versionName).apply()
    }

    fun lastCheckMs(context: Context): Long =
        context.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_CHECK, 0L)

    fun markChecked(context: Context) {
        context.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
    }

    // ------------------------------------------------------------ release feed

    private fun fetchText(url: String, accept: String, label: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("User-Agent", "KuroAndroid-Updater")
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("$label returned HTTP ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }

    suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        // Prefer the Kuro backend (cached, avoids GitHub rate limits); fall
        // back to GitHub directly if the backend is unreachable.
        try {
            parseBackendRelease(fetchText(BACKEND_UPDATE_API, "application/json", "Kuro API"))
        } catch (_: Throwable) {
            parseLatestRelease(fetchText(RELEASES_API, "application/vnd.github+json", "GitHub"))
        }
    }

    /** Parses the Kuro `/api/update` JSON payload. */
    internal fun parseBackendRelease(json: String): UpdateInfo? {
        val obj = try {
            JsonParser.parseString(json).asJsonObject
        } catch (_: Throwable) {
            return null
        }
        val tag = obj.get("tagName")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val versionRaw = obj.get("version")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val version = UpdateVersion.normalize(versionRaw.ifEmpty { tag })
        if (version.isEmpty()) return null
        val apkUrl = obj.get("apkUrl")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (apkUrl.isEmpty()) return null
        val size = obj.get("sizeBytes")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
        val releaseUrl = obj.get("releaseUrl")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
            ?: FALLBACK_RELEASE_URL
        val mandatory = obj.get("mandatory")?.takeIf { !it.isJsonNull }?.asBoolean ?: true
        return UpdateInfo(
            versionName = version,
            tagName = tag.ifEmpty { "v$version" },
            apkUrl = apkUrl,
            sizeBytes = size,
            releaseUrl = releaseUrl,
            mandatory = mandatory,
        )
    }

    /** Parses the GitHub "latest release" JSON and picks the release-signed APK. */
    internal fun parseLatestRelease(json: String): UpdateInfo? {
        val obj = try {
            JsonParser.parseString(json).asJsonObject
        } catch (_: Throwable) {
            return null
        }
        val tag = obj.get("tag_name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (tag.isEmpty()) return null
        val version = UpdateVersion.normalize(tag)
        if (version.isEmpty()) return null

        data class Asset(val name: String, val url: String, val size: Long)

        val assetsNode = obj.get("assets")?.takeIf { it.isJsonArray }?.asJsonArray
        val assets = assetsNode?.mapNotNull { el ->
            try {
                val a = el.asJsonObject
                val name = a.get("name")?.takeIf { !it.isJsonNull }?.asString ?: return@mapNotNull null
                val url = a.get("browser_download_url")?.takeIf { !it.isJsonNull }?.asString ?: return@mapNotNull null
                val size = a.get("size")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                Asset(name, url, size)
            } catch (_: Throwable) {
                null
            }
        }.orEmpty()

        fun isApk(a: Asset) = a.name.endsWith(".apk", ignoreCase = true)
        val apk = assets.firstOrNull { isApk(it) && it.name.startsWith("kuro-release-", ignoreCase = true) }
            ?: assets.firstOrNull { isApk(it) && it.name.equals("app-release.apk", ignoreCase = true) }
            ?: assets.firstOrNull { isApk(it) && it.name.contains("release", ignoreCase = true) }
            ?: assets.firstOrNull { isApk(it) && !it.name.contains("debug", ignoreCase = true) }
            ?: return null

        val htmlUrl = obj.get("html_url")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
            ?: FALLBACK_RELEASE_URL
        return UpdateInfo(
            versionName = version,
            tagName = tag,
            apkUrl = apk.url,
            sizeBytes = apk.size,
            releaseUrl = htmlUrl,
            mandatory = true,
        )
    }

    // ------------------------------------------------------------ download

    fun updateDir(context: Context): File =
        File(context.applicationContext.filesDir, "updates").apply { mkdirs() }

    fun apkFile(context: Context, versionName: String): File {
        val safe = versionName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "latest" }
        return File(updateDir(context), "kuro-$safe.apk")
    }

    /**
     * Downloads the APK to app-private storage and returns the file. Re-uses an
     * already-downloaded, valid APK for the same version. [onProgress] is
     * invoked from a background thread with 0..100.
     */
    suspend fun downloadApk(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val target = apkFile(app, info.versionName)
            if (target.exists() && target.length() > 0L && validateApk(app, target) == null) {
                onProgress(100)
                return@withContext target
            }
            val part = File(target.parentFile, target.name + ".part")
            try {
                val request = Request.Builder()
                    .url(info.apkUrl)
                    .header("User-Agent", "KuroAndroid-Updater")
                    .build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Download failed (HTTP ${resp.code})")
                    val body = resp.body ?: throw IOException("Empty response")
                    val total = body.contentLength().takeIf { it > 0L } ?: info.sizeBytes
                    var written = 0L
                    var lastPct = -1
                    body.byteStream().use { input ->
                        FileOutputStream(part).use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val read = input.read(buf)
                                if (read < 0) break
                                output.write(buf, 0, read)
                                written += read
                                if (total > 0L) {
                                    val pct = ((written * 100L) / total).toInt().coerceIn(0, 100)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                        }
                    }
                }
                if (part.length() <= 0L) throw IOException("Downloaded APK is empty")
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                onProgress(100)
                target
            } catch (e: Throwable) {
                try {
                    part.delete()
                } catch (_: Throwable) {
                }
                throw e
            }
        }

    // ------------------------------------------------------------ verification

    /** Returns null when [file] is a valid APK for this app, else a message. */
    fun validateApk(context: Context, file: File): String? {
        val pm = context.applicationContext.packageManager
        val archive = archiveInfo(pm, file) ?: return "The downloaded file isn't a valid APK."
        if (archive.packageName != context.packageName) {
            return "The downloaded APK belongs to a different app."
        }
        // The system installer enforces versionCode/signature rules; here we only
        // reject archives that are clearly not a KURO APK for this release.
        return null
    }

    /** True when the downloaded APK is signed with the same key as the installed app. */
    fun hasSameSigner(context: Context, apkFile: File): Boolean {
        return try {
            val pm = context.applicationContext.packageManager
            val archive = archiveInfo(pm, apkFile) ?: return false
            val installed = installedInfo(pm, context.packageName) ?: return false
            val a = signerDigests(installed)
            val b = signerDigests(archive)
            a.isNotEmpty() && a == b
        } catch (_: Throwable) {
            // Don't block the install on OEM PackageManager quirks; the system installer verifies signatures.
            true
        }
    }

    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, file: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(signingFlags().toLong()))
        } else {
            pm.getPackageArchiveInfo(file.absolutePath, signingFlags())
        }

    @Suppress("DEPRECATION")
    private fun installedInfo(pm: PackageManager, packageName: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(signingFlags().toLong()))
        } else {
            pm.getPackageInfo(packageName, signingFlags())
        }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): List<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        } ?: return emptyList()
        return sigs.map { sig ->
            val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
            digest.joinToString("") { "%02x".format(it) }
        }.sorted()
    }

    // ------------------------------------------------------------ install

    /** True when Android allows KURO to request package installs (API 26+). */
    fun canRequestPackageInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.applicationContext.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    /**
     * Opens the system installer for the downloaded APK. The system performs an
     * in-place update, keeping all app data, because the APK is signed with the
     * same release key and the package name matches.
     */
    fun installApk(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri("apk", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** Opens GitHub's release page for the latest version (used in dialogs). */
    fun openReleasePage(context: Context, url: String = FALLBACK_RELEASE_URL) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {
        }
    }
}

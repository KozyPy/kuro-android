package com.kozy.kuro.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Resolves Ravok playback URLs on the device.
 *
 * Ravok signs the HLS master URL for the IP address that calls `getVideo`, so a
 * URL fetched by the backend is rejected when the phone tries to play it. The
 * API therefore sends only the episode hash; each device redeems it here and
 * gets a master URL signed for its own connection.
 */
object RavokResolver {

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** Signed links stay valid for roughly two hours; refresh well before that. */
    private const val TTL_MS = 15 * 60 * 1000L

    private data class Cached(val url: String, val fetchedAt: Long)

    private val cache = ConcurrentHashMap<String, Cached>()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * Returns a directly playable URL for [source]. Non-Ravok sources already
     * carry their URL; Ravok sources are redeemed (and cached) per device.
     */
    suspend fun resolveUrl(source: StreamSource): String {
        val hash = source.hash?.trim().orEmpty()
        if (source.resolver != "ravok" || hash.isBlank()) return source.url
        val now = System.currentTimeMillis()
        cache[hash]?.let { if (now - it.fetchedAt < TTL_MS) return it.url }
        val url = withContext(Dispatchers.IO) { fetch(hash) }
        cache[hash] = Cached(url, now)
        return url
    }

    fun clearCache() {
        cache.clear()
    }

    private fun fetch(hash: String): String {
        val encodedHash = URLEncoder.encode(hash, "UTF-8")
        val form = "hash=$encodedHash&r=${URLEncoder.encode("https://ravok.buzz/", "UTF-8")}"
        val request = Request.Builder()
            .url("https://ravok.buzz/player/index.php?data=$encodedHash&do=getVideo")
            .header("User-Agent", UA)
            .header("Referer", "https://ravok.buzz/video/$hash")
            .header("Origin", "https://ravok.buzz")
            .header("X-Requested-With", "XMLHttpRequest")
            .post(form.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Playback server error (${response.code}). Try another server.")
            }
            val text = response.body?.string().orEmpty()
            val json = try {
                JSONObject(text)
            } catch (_: Throwable) {
                throw IOException("Playback server returned an unexpected response")
            }
            val url = json.optString("videoSource").ifBlank { json.optString("securedLink") }
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                throw IOException("Playback server did not return a playable stream")
            }
            return url
        }
    }
}

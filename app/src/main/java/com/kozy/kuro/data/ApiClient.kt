package com.kozy.kuro.data

import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ApiException(message: String) : IOException(message)

/** Thin OkHttp + Gson client for the Kuro API (kuro-api on Vercel). */
class ApiClient(private val baseUrl: String = BASE_URL) {

    private val gson = Gson()

    private val client = KuroHttp.client

    private suspend fun getText(path: String, params: Map<String, String?> = emptyMap()): String {
        val urlBuilder = (baseUrl.trimEnd('/') + path).toHttpUrl().newBuilder()
        params.forEach { (key, value) -> if (!value.isNullOrBlank()) urlBuilder.addQueryParameter(key, value) }
        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("Accept", "application/json")
            .header("User-Agent", "KuroAndroid/1.0")
            .build()
        return suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation {
                try {
                    call.cancel()
                } catch (_: Throwable) {
                }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(ApiException(e.message ?: "Network error"))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { r ->
                        val body = r.body?.string().orEmpty()
                        if (!r.isSuccessful) {
                            val message = try {
                                JsonParser.parseString(body).asJsonObject.get("error")?.asString
                            } catch (_: Throwable) {
                                null
                            }
                            if (cont.isActive) {
                                cont.resumeWithException(ApiException(message ?: "Server error ${r.code}"))
                            }
                        } else if (cont.isActive) {
                            cont.resume(body)
                        }
                    }
                }
            })
        }
    }

    suspend fun home(): HomeResponse =
        gson.fromJson(getText("/api/home"), HomeResponse::class.java)

    suspend fun browse(
        sort: String,
        genres: List<String>,
        page: Int,
        seed: String,
    ): BrowseResponse = gson.fromJson(
        getText(
            "/api/browse",
            mapOf(
                "sort" to sort,
                "page" to page.toString(),
                "seed" to seed,
                "genres" to genres.joinToString(","),
            ),
        ),
        BrowseResponse::class.java,
    )

    suspend fun movies(type: String, page: Int): BrowseResponse =
        gson.fromJson(
            getText(
                "/api/movies",
                mapOf("type" to type, "page" to page.toString()),
            ),
            BrowseResponse::class.java,
        )

    suspend fun search(query: String): SearchResponse =
        gson.fromJson(getText("/api/search", mapOf("q" to query)), SearchResponse::class.java)

    suspend fun suggest(query: String): SearchResponse =
        gson.fromJson(getText("/api/suggest", mapOf("q" to query)), SearchResponse::class.java)

    suspend fun anime(id: String): AnimeDetail {
        return try {
            gson.fromJson(getText("/api/anime/$id"), AnimeDetail::class.java)
        } catch (e: ApiException) {
            // MovieBox movie ids are served by /api/movie/:id.
            gson.fromJson(getText("/api/movie/$id"), AnimeDetail::class.java)
        }
    }

    suspend fun stream(
        id: String,
        ep: Int,
        audio: String,
        lang: String,
        mal: String?,
    ): StreamResponse = gson.fromJson(
        getText(
            "/api/stream",
            mapOf(
                "id" to id,
                "ep" to ep.toString(),
                "audio" to audio,
                "lang" to lang,
                "mal" to mal,
            ),
        ),
        StreamResponse::class.java,
    )

    companion object {
        /** Production backend (kuro-api deployed on Vercel). */
        const val BASE_URL = "https://kuro-api-rho.vercel.app"
    }
}

package com.kozy.kuro.data

import android.content.Context
import android.os.Build
import java.io.IOException
import java.net.URLEncoder
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Fire-and-forget install/update ping to the Kuro backend, which forwards the
 * message to the official Telegram bot. It never blocks app start.
 */
object InstallNotifier {

    private const val API_BASE = "https://kuro-api-rho.vercel.app"

    private val client = OkHttpClient()

    fun notify(context: Context) {
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val device = "${Build.MANUFACTURER} ${Build.MODEL}"
            val pairs = listOf(
                "version" to info.versionName.orEmpty(),
                "build" to info.versionCode.toString(),
                "device" to device,
                "source" to "launch"
            )
            val body = pairs.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }
            val request = Request.Builder()
                .url(API_BASE + "/api/telemetry/install")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .post(body.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                .build()
            client.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    // Best effort only.
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.close()
                    } catch (_: Exception) {
                    }
                }
            })
        } catch (_: Exception) {
        }
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, "UTF-8")
    }
}

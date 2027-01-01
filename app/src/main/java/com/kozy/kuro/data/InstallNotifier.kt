package com.kozy.kuro.data

import android.content.Context
import android.os.Build
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.Executors
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Fire-and-forget install/update ping to the Kuro backend, which forwards the
 * message to the official Telegram bot. It never blocks app start.
 */
object InstallNotifier {

    private const val API_BASE = "https://kuro-api-rho.vercel.app"

    // Shared connection pool with the rest of the app.
    private val client = KuroHttp.client

    // The ping runs on its own single thread so app startup never waits on
    // PackageManager or network setup.
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "kuro-install-ping").apply { isDaemon = true }
    }

    fun notify(context: Context) {
        val appContext = context.applicationContext
        try {
            executor.execute {
                try {
                    val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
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
        } catch (_: Exception) {
        }
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, "UTF-8")
    }
}

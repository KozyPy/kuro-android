package com.kozy.kuro.data

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Single shared OkHttp client for the whole app.
 *
 * OkHttp keeps a connection pool and a dispatcher thread pool per client, so
 * creating one client per class (API, downloads, updater, resolver, install
 * ping) meant every feature paid its own TCP/TLS handshake and idle threads.
 * Sharing one client also lets the API connection be reused by the next call.
 */
object KuroHttp {

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

package com.callpilot.phone.ai

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared warm OkHttp clients for Gemini Live, Gemini Transcribe, and Groq Whisper so
 * DNS resolution, TCP sockets, and TLS sessions stay pooled across turns and calls.
 */
object AiHttpClients {
    private val sharedPool = ConnectionPool(8, 5, TimeUnit.MINUTES)

    val liveWebSocketClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(sharedPool)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val restApiClient: OkHttpClient = liveWebSocketClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .pingInterval(0, TimeUnit.MILLISECONDS)
        .build()
}

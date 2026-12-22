package com.nimbus.messenger.data.remote

import com.nimbus.messenger.BuildConfig

/**
 * Points the app at Supabase. Values come from `local.properties`:
 * - SUPABASE_URL
 * - SUPABASE_ANON_KEY
 *
 * Prefer the official [io.github.jan.supabase.SupabaseClient] (wired in Koin) over
 * raw Retrofit for Supabase tables. Retrofit [REST_BASE_URL] remains available for
 * learning / custom endpoints.
 */
object NetworkConfig {
    val SUPABASE_URL: String = BuildConfig.SUPABASE_URL
    val SUPABASE_ANON_KEY: String = BuildConfig.SUPABASE_ANON_KEY

    /** PostgREST base (used if you call Supabase via Retrofit). */
    val REST_BASE_URL: String
        get() = if (SUPABASE_URL.isNotBlank()) {
            SUPABASE_URL.trimEnd('/') + "/rest/v1/"
        } else {
            "https://api.nimbus.invalid/v1/"
        }

    /**
     * Raw OkHttp WebSocket URL (legacy demo path). Prefer supabase-kt Realtime
     * module for real message push — it speaks Supabase's realtime protocol.
     */
    val SOCKET_URL: String
        get() = if (SUPABASE_URL.isNotBlank() && SUPABASE_ANON_KEY.isNotBlank()) {
            "wss://${SUPABASE_URL.removePrefix("https://").removePrefix("http://").trimEnd('/')}" +
                "/realtime/v1/websocket?apikey=$SUPABASE_ANON_KEY&vsn=1.0.0"
        } else {
            "wss://echo.websocket.events"
        }

    val isConfigured: Boolean
        get() = SUPABASE_URL.isNotBlank() && SUPABASE_ANON_KEY.isNotBlank()
}

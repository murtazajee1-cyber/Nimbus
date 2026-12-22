package com.nimbus.messenger.data.remote.supabase

import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.data.remote.NetworkConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage

/**
 * Builds the official Supabase Kotlin client for this app.
 */
object SupabaseProvider {

    fun createClient(): SupabaseClient {
        check(NetworkConfig.isConfigured) {
            "Missing SUPABASE_URL / SUPABASE_ANON_KEY in local.properties. Sync Gradle after adding them."
        }
        NimbusCloudLog.step(
            "Creating SupabaseClient url=${NetworkConfig.SUPABASE_URL} " +
                "(Postgrest + Auth + Realtime + Storage)"
        )
        val client = createSupabaseClient(
            supabaseUrl = NetworkConfig.SUPABASE_URL,
            supabaseKey = NetworkConfig.SUPABASE_ANON_KEY
        ) {
            install(Postgrest)
            install(Auth) {
                // Deep link for email-confirm / OAuth return (must match Manifest + Supabase Redirect URLs)
                scheme = "com.nimbus.messenger"
                host = "login-callback"
            }
            install(Realtime)
            install(Storage)
        }
        NimbusCloudLog.ok("SupabaseClient ready")
        return client
    }
}

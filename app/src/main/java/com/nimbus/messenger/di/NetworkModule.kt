@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.nimbus.messenger.di

import com.nimbus.messenger.data.remote.NetworkConfig
import com.nimbus.messenger.data.remote.api.NimbusApi
import com.nimbus.messenger.data.remote.socket.NimbusSocketClient
import com.nimbus.messenger.data.remote.supabase.SupabaseProvider
import io.github.jan.supabase.SupabaseClient
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.koin.dsl.module
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

val networkModule = module {

    single {
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
        }
    }

    single {
        HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }
    }

    single {
        OkHttpClient.Builder()
            .addInterceptor(get<HttpLoggingInterceptor>())
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    // Official Supabase client (PostgREST + Auth + Realtime) — preferred over TodoList sample.
    single<SupabaseClient> { SupabaseProvider.createClient() }

    single<NimbusApi> {
        val json = get<Json>()
        Retrofit.Builder()
            .baseUrl(NetworkConfig.REST_BASE_URL)
            .client(get())
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(NimbusApi::class.java)
    }

    single { NimbusSocketClient(get(), NetworkConfig.SOCKET_URL) }
}

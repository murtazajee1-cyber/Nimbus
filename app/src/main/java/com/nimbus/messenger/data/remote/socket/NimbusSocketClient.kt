package com.nimbus.messenger.data.remote.socket

import android.util.Log
import com.nimbus.messenger.domain.model.ConnectionState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin, self-contained OkHttp WebSocket wrapper that exposes its lifecycle as a
 * [StateFlow] and inbound frames as a [SharedFlow]. Handles a single connection at a
 * time with a simple manual reconnect gate.
 */
class NimbusSocketClient(
    private val okHttpClient: OkHttpClient,
    private val url: String
) {
    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _incoming = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val incoming: SharedFlow<String> = _incoming.asSharedFlow()

    private var webSocket: WebSocket? = null
    private val manuallyClosed = AtomicBoolean(false)

    @Synchronized
    fun connect() {
        if (_connectionState.value != ConnectionState.DISCONNECTED) return
        manuallyClosed.set(false)
        _connectionState.value = ConnectionState.CONNECTING
        val request = Request.Builder().url(url).build()
        webSocket = okHttpClient.newWebSocket(request, listener)
    }

    @Synchronized
    fun disconnect() {
        manuallyClosed.set(true)
        webSocket?.close(NORMAL_CLOSURE, "client closing")
        webSocket = null
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    fun send(payload: String): Boolean = webSocket?.send(payload) ?: false

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            _connectionState.value = ConnectionState.CONNECTED
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            _incoming.tryEmit(text)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL_CLOSURE, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            _connectionState.value = ConnectionState.DISCONNECTED
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.w(TAG, "Socket failure: ${t.message}")
            _connectionState.value = ConnectionState.DISCONNECTED
            this@NimbusSocketClient.webSocket = null
        }
    }

    private companion object {
        const val TAG = "NimbusSocket"
        const val NORMAL_CLOSURE = 1000
    }
}

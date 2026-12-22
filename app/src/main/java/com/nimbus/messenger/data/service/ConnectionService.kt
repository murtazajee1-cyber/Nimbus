package com.nimbus.messenger.data.service

/**
 * Legacy entry point — delegates to [RealtimeListenerService] (Supabase Realtime,
 * not the demo echo WebSocket). Kept so Settings / older call sites keep working.
 */
typealias ConnectionService = RealtimeListenerService

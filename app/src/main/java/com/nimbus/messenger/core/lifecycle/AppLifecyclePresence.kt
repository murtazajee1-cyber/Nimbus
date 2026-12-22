package com.nimbus.messenger.core.lifecycle

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.nimbus.messenger.domain.repository.PresenceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Marks the user online when the app is foregrounded, offline when backgrounded. */
class AppLifecyclePresence(
    private val presenceRepository: PresenceRepository
) : DefaultLifecycleObserver {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStart(owner: LifecycleOwner) {
        scope.launch { runCatching { presenceRepository.setOnline(true) } }
    }

    override fun onStop(owner: LifecycleOwner) {
        scope.launch { runCatching { presenceRepository.setOnline(false) } }
    }
}

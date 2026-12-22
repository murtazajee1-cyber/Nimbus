package com.nimbus.messenger.domain.repository

import com.nimbus.messenger.domain.model.User
import kotlinx.coroutines.flow.Flow

interface AuthRepository {
    val isLoggedIn: Flow<Boolean>
    val currentUser: Flow<User?>
    val needsCryptoUnlock: Flow<Boolean>

    suspend fun signIn(email: String, password: String, displayName: String)
    suspend fun signUp(email: String, password: String, displayName: String)
    /** After email-confirm deep link, import Supabase session into local login state. */
    suspend fun completePendingSession(password: String? = null)
    /** Finish crypto setup when email-confirm had no stored password. */
    suspend fun finishCryptoSetup(password: String)
    /** If Supabase session exists but local login incomplete, show crypto unlock. */
    suspend fun reconcilePendingSession()
    suspend fun changePassword(currentPassword: String, newPassword: String)
    suspend fun updateProfile(displayName: String, about: String)
    suspend fun updateAvatar(jpegBytes: ByteArray)
    suspend fun signOut()
}

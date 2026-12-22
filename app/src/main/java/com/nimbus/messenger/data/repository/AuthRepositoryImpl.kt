package com.nimbus.messenger.data.repository

import com.nimbus.messenger.core.util.NimbusCloudLog
import com.nimbus.messenger.core.util.NimbusCryptoLog
import com.nimbus.messenger.data.crypto.CryptoSessionDao
import com.nimbus.messenger.data.crypto.IdentityBackupCipher
import com.nimbus.messenger.data.crypto.KeyManager
import com.nimbus.messenger.data.crypto.PendingCryptoPasswordStore
import com.nimbus.messenger.data.local.dao.UserDao
import com.nimbus.messenger.data.local.entity.UserEntity
import com.nimbus.messenger.data.mapper.toDomain
import com.nimbus.messenger.data.preferences.UserPreferencesDataSource
import com.nimbus.messenger.data.remote.supabase.IdentityBackupRow
import com.nimbus.messenger.data.remote.supabase.SupabaseMessengerDataSource
import com.nimbus.messenger.domain.model.User
import com.nimbus.messenger.domain.repository.AuthRepository
import com.nimbus.messenger.domain.repository.ChatRepository
import com.nimbus.messenger.domain.repository.PresenceRepository
import com.nimbus.messenger.domain.repository.PushRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class AuthRepositoryImpl(
    private val prefs: UserPreferencesDataSource,
    private val userDao: UserDao,
    private val cloud: SupabaseMessengerDataSource,
    private val supabase: SupabaseClient,
    private val keyManager: KeyManager,
    private val cryptoSessionDao: CryptoSessionDao,
    private val chatRepository: ChatRepository,
    private val pendingCryptoPassword: PendingCryptoPasswordStore,
    private val presenceRepository: PresenceRepository,
    private val pushRepository: PushRepository
) : AuthRepository {

    override val isLoggedIn: Flow<Boolean> =
        prefs.preferences.map { it.isLoggedIn }

    override val currentUser: Flow<User?> =
        userDao.observeSelf().map { it?.toDomain() }

    override val needsCryptoUnlock: Flow<Boolean> =
        prefs.preferences.map { it.awaitingCryptoPassword && !it.isLoggedIn }

    override suspend fun signIn(email: String, password: String, displayName: String) {
        require(cloud.isReady) { "Supabase is not configured" }
        val normalized = email.trim().lowercase()
        NimbusCloudLog.step("Auth signIn email=$normalized")

        supabase.auth.signInWith(Email) {
            this.email = normalized
            this.password = password
        }
        val uid = supabase.auth.currentUserOrNull()?.id
            ?: error("Sign-in succeeded but no user id")

        if (!cloud.isFirmMember(normalized)) {
            supabase.auth.signOut()
            error(firmInviteError(normalized))
        }

        persistLocalUser(
            uid,
            displayName.ifBlank { normalized.substringBefore("@") },
            normalized,
            password
        )
        NimbusCloudLog.ok("Firm sign-in complete uid=$uid")
    }

    override suspend fun signUp(email: String, password: String, displayName: String) {
        require(cloud.isReady) { "Supabase is not configured" }
        val normalized = email.trim().lowercase()
        NimbusCloudLog.step("Auth signUp email=$normalized")

        supabase.auth.signUpWith(Email) {
            this.email = normalized
            this.password = password
        }
        val uid = supabase.auth.currentUserOrNull()?.id
        if (uid == null) {
            pendingCryptoPassword.store(normalized, password)
            error(
                "Account created. Confirm email in your inbox, then Sign in. " +
                    "If the link opens localhost and fails: in Supabase Dashboard → Authentication → " +
                    "URL Configuration set Site URL to com.nimbus.messenger://login-callback " +
                    "and add that to Redirect URLs — or turn OFF Confirm email for development."
            )
        }

        if (!cloud.isFirmMember(normalized)) {
            supabase.auth.signOut()
            pendingCryptoPassword.clear(normalized)
            error(firmInviteError(normalized))
        }

        persistLocalUser(uid, displayName.trim(), normalized, password)
        NimbusCloudLog.ok("Firm sign-up complete uid=$uid")
    }

    override suspend fun completePendingSession(password: String?) {
        val user = supabase.auth.currentUserOrNull() ?: return
        val email = user.email?.trim()?.lowercase()
            ?: error("Email confirmation succeeded but no email on session")
        NimbusCloudLog.step("Auth completePendingSession email=$email")

        if (!cloud.isFirmMember(email)) {
            supabase.auth.signOut()
            prefs.setAwaitingCryptoPassword(false)
            error(firmInviteError(email))
        }

        val resolvedPassword = password?.takeIf { it.isNotBlank() }
            ?: pendingCryptoPassword.consume(email)
        if (resolvedPassword.isNullOrBlank()) {
            prefs.setAwaitingCryptoPassword(true)
            NimbusCloudLog.info("Email confirmed — awaiting account password for encryption restore")
            return
        }

        val displayName = email.substringBefore("@")
        prefs.setAwaitingCryptoPassword(false)
        persistLocalUser(user.id, displayName, email, resolvedPassword)
        NimbusCloudLog.ok("Email-confirm login complete uid=${user.id}")
    }

    override suspend fun finishCryptoSetup(password: String) {
        require(password.length >= 6) { "Password must be at least 6 characters" }
        completePendingSession(password)
        if (!prefs.preferences.first().isLoggedIn) {
            error("Could not restore encryption keys — check your account password")
        }
    }

    override suspend fun reconcilePendingSession() {
        if (prefs.preferences.first().isLoggedIn) return
        val session = supabase.auth.currentUserOrNull() ?: return
        if (prefs.preferences.first().awaitingCryptoPassword) return
        NimbusCloudLog.info("Supabase session without local login — awaiting crypto password")
        prefs.setAwaitingCryptoPassword(true)
        session.email?.trim()?.lowercase()?.let { email ->
            if (!cloud.isFirmMember(email)) {
                supabase.auth.signOut()
                prefs.setAwaitingCryptoPassword(false)
            }
        }
    }

    override suspend fun changePassword(currentPassword: String, newPassword: String) {
        require(currentPassword.length >= 6) { "Current password must be at least 6 characters" }
        require(newPassword.length >= 6) { "New password must be at least 6 characters" }
        require(currentPassword != newPassword) { "New password must differ from current password" }

        val uid = prefs.preferences.first().currentUserId
            ?: error("Sign in to change your password")
        val email = prefs.preferences.first().email
            .ifBlank { cloud.sessionEmail().orEmpty() }
        val oldPassword = currentPassword

        requireBackupLookup(uid)?.let { backup ->
            val unlocked = IdentityBackupCipher.decrypt(
                backup.salt,
                backup.ciphertext,
                oldPassword,
                uid
            )
            require(unlocked != null) {
                "Current password is incorrect — could not unlock your encryption backup"
            }
        }

        supabase.auth.updateUser {
            password = newPassword
            this.currentPassword = oldPassword
        }
        uploadIdentityBackup(uid, newPassword)
        if (email.isNotBlank()) {
            pendingCryptoPassword.store(email, newPassword)
        }
        NimbusCloudLog.ok("Password changed and identity backup re-uploaded")
    }

    override suspend fun updateProfile(displayName: String, about: String) {
        val self = userDao.observeSelf().first() ?: return
        val updated = self.copy(displayName = displayName, about = about)
        userDao.upsert(updated)
        prefs.updateProfile(displayName)
        if (cloud.isReady) {
            val email = prefs.preferences.first().email
                .ifBlank { cloud.sessionEmail().orEmpty() }
            cloud.upsertProfile(updated, email)
        }
    }

    override suspend fun updateAvatar(jpegBytes: ByteArray) {
        val self = userDao.observeSelf().first() ?: return
        require(jpegBytes.isNotEmpty()) { "Photo is empty" }
        val compressed = com.nimbus.messenger.core.util.ImageCompress.forUpload(jpegBytes)
        val url = if (cloud.isReady) {
            cloud.uploadPublicAvatar(self.id, compressed).getOrElse { throw it }
        } else {
            error("Supabase is required to upload a photo")
        }
        val updated = self.copy(avatarUrl = url)
        userDao.upsert(updated)
        prefs.setCurrentUser(
            id = self.id,
            name = self.displayName,
            email = prefs.preferences.first().email,
            avatar = url
        )
        cloud.upsertProfile(updated, prefs.preferences.first().email)
    }

    override suspend fun signOut() {
        NimbusCloudLog.info("Sign-out")
        runCatching { presenceRepository.setOnline(false) }
        runCatching { pushRepository.onSignedOut() }
        runCatching { supabase.auth.signOut() }
        cryptoSessionDao.clearAll()
        NimbusCryptoLog.info("Crypto sessions cleared on sign-out")
        pendingCryptoPassword.clear()
        prefs.setAwaitingCryptoPassword(false)
        chatRepository.clearLocalMessagingData()
        userDao.deleteSelf()
        prefs.clearUser()
    }

    private suspend fun persistLocalUser(
        uid: String,
        displayName: String,
        email: String,
        password: String?
    ) {
        // Look up the backup before changing anything local, so a failed lookup is safe to retry.
        val backup = if (password.isNullOrBlank()) null else requireBackupLookup(uid)

        chatRepository.clearLocalMessagingData()
        cryptoSessionDao.clearAll()
        NimbusCryptoLog.info("Crypto sessions cleared on sign-in")

        if (!password.isNullOrBlank()) {
            if (backup != null) {
                val restored = restoreIdentityFromBackup(backup, uid, password)
                require(restored) {
                    "Wrong password — could not restore your encryption keys. " +
                        "Use the same password as your original phone."
                }
            }
        }
        if (!keyManager.hasIdentity()) {
            keyManager.getOrCreateIdentity()
            NimbusCryptoLog.info("New encryption identity created for this device")
        }

        val entity = UserEntity(
            id = uid,
            displayName = displayName,
            phoneNumber = "",
            avatarUrl = null,
            about = "Available",
            lastSeen = System.currentTimeMillis(),
            isOnline = true,
            isSelf = true,
            isContact = false
        )
        // setCurrentUser() replaces the sign-in screen, which cancels its ViewModel scope.
        // Key publishing and the identity backup must still finish after that.
        withContext(NonCancellable) {
            userDao.clearSelfFlags()
            userDao.upsert(entity)
            prefs.setCurrentUser(uid, displayName, email, null)
            finishCloudLogin(uid, entity, email, password)
        }
    }

    private suspend fun finishCloudLogin(
        uid: String,
        entity: UserEntity,
        email: String,
        password: String?
    ) {
        cloud.upsertProfile(entity, email)
            .onSuccess {
                publishCryptoKeys(uid)
                if (!password.isNullOrBlank()) {
                    uploadIdentityBackup(uid, password)
                }
                pullCloudHistoryAfterLogin()
                runCatching { presenceRepository.setOnline(true) }
                runCatching { pushRepository.syncBackgroundListener() }
            }
            .onFailure {
                NimbusCloudLog.fail(
                    "Profile sync failed — encryption keys not published. " +
                        "Fix profiles RLS then Sign out + Sign in.",
                    it
                )
            }
    }

    /** Returns null only when the server confirms there is no backup. */
    private suspend fun requireBackupLookup(uid: String): IdentityBackupRow? =
        cloud.fetchIdentityBackup(uid).getOrElse { cause ->
            throw IllegalStateException(
                "Could not check your encryption backup. Check your connection and try again.",
                cause
            )
        }

    private fun restoreIdentityFromBackup(
        row: IdentityBackupRow,
        uid: String,
        password: String
    ): Boolean {
        val payload = IdentityBackupCipher.decrypt(row.salt, row.ciphertext, password, uid)
        if (payload == null) {
            NimbusCryptoLog.fail(
                "Could not unlock identity backup — check password matches this account",
                null
            )
            return false
        }
        keyManager.importKeys(payload.identity, payload.oneTimePrekeys)
        return true
    }

    private suspend fun uploadIdentityBackup(uid: String, password: String) {
        val (salt, ciphertext) = IdentityBackupCipher.encrypt(
            IdentityBackupCipher.Payload(
                identity = keyManager.getOrCreateIdentity(),
                oneTimePrekeys = keyManager.loadOneTimePrekeys()
            ),
            password,
            uid
        )
        cloud.uploadIdentityBackup(uid, salt, ciphertext)
    }

    private fun firmInviteError(email: String): String =
        "Email not invited: $email. In Supabase SQL Editor run: " +
            "insert into firm_members (email, display_name) values ('$email', 'Your Name') " +
            "on conflict (email) do update set is_active = true;"

    private suspend fun publishCryptoKeys(uid: String) {
        NimbusCryptoLog.step("Publish identity + OTPK pool")
        val identity = keyManager.getOrCreateIdentity()
        val fresh = keyManager.ensureOneTimePrekeyPool()
        val batch = if (fresh.isNotEmpty()) fresh else keyManager.generateOneTimePrekeys(20)
        cloud.publishKeys(uid, identity, batch)
            .onSuccess { NimbusCryptoLog.ok("Keys published for $uid (+${batch.size} OTPKs)") }
            .onFailure { NimbusCryptoLog.fail("Key publish failed", it) }
    }

    private suspend fun pullCloudHistoryAfterLogin() {
        if (!cloud.isReady) return
        runCatching {
            chatRepository.syncChatsFromCloud(repairDuplicates = false)
            chatRepository.syncFromCloud()
            chatRepository.redDecryptAllChats()
        }.onSuccess {
            NimbusCloudLog.ok("Post-login cloud history synced + messages re-decrypted")
        }.onFailure {
            NimbusCloudLog.fail("Post-login cloud sync failed", it)
        }
    }
}

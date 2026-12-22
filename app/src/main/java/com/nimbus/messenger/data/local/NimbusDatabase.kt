package com.nimbus.messenger.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.nimbus.messenger.data.crypto.CryptoSessionDao
import com.nimbus.messenger.data.crypto.CryptoSessionEntity
import com.nimbus.messenger.data.local.dao.ChatDao
import com.nimbus.messenger.data.local.dao.ChatMemberDao
import com.nimbus.messenger.data.local.dao.MessageDao
import com.nimbus.messenger.data.local.dao.UserDao
import com.nimbus.messenger.data.local.entity.ChatEntity
import com.nimbus.messenger.data.local.entity.ChatMemberEntity
import com.nimbus.messenger.data.local.entity.MessageEntity
import com.nimbus.messenger.data.local.entity.UserEntity

@Database(
    entities = [
        UserEntity::class,
        ChatEntity::class,
        ChatMemberEntity::class,
        MessageEntity::class,
        CryptoSessionEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class NimbusDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun chatDao(): ChatDao
    abstract fun chatMemberDao(): ChatMemberDao
    abstract fun messageDao(): MessageDao
    abstract fun cryptoSessionDao(): CryptoSessionDao

    companion object {
        const val NAME = "nimbus.db"
    }
}

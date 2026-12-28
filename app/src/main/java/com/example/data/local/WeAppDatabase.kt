package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CachedPostEntity::class,
        CachedReelEntity::class,
        CachedStatusEntity::class,
        CachedChatThreadEntity::class,
        CachedChatMessageEntity::class,
        OutboxActionEntity::class,
        UnreadNotificationEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class WeAppDatabase : RoomDatabase() {
    abstract fun feedCacheDao(): FeedCacheDao
    abstract fun chatCacheDao(): ChatCacheDao
    abstract fun outboxDao(): OutboxDao
    abstract fun unreadNotificationDao(): UnreadNotificationDao

    companion object {
        @Volatile
        private var instance: WeAppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS unread_notification_messages (
                        messageId TEXT NOT NULL PRIMARY KEY,
                        chatId TEXT NOT NULL,
                        senderUid TEXT NOT NULL,
                        senderName TEXT NOT NULL,
                        senderPhoto TEXT NOT NULL DEFAULT '',
                        messageText TEXT NOT NULL,
                        messageType TEXT NOT NULL DEFAULT 'text',
                        imageUrl TEXT NOT NULL DEFAULT '',
                        voiceDuration INTEGER NOT NULL DEFAULT 0,
                        isGroup INTEGER NOT NULL DEFAULT 0,
                        groupName TEXT NOT NULL DEFAULT '',
                        sentAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_unread_notification_messages_chatId_sentAt ON unread_notification_messages (chatId, sentAt)"
                )
            }
        }

        fun get(context: Context): WeAppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WeAppDatabase::class.java,
                    "weapp_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

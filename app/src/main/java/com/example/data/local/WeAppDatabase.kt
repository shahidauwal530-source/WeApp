package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CachedPostEntity::class,
        CachedReelEntity::class,
        CachedStatusEntity::class,
        CachedChatThreadEntity::class,
        CachedChatMessageEntity::class,
        OutboxActionEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class WeAppDatabase : RoomDatabase() {
    abstract fun feedCacheDao(): FeedCacheDao
    abstract fun chatCacheDao(): ChatCacheDao
    abstract fun outboxDao(): OutboxDao

    companion object {
        @Volatile
        private var instance: WeAppDatabase? = null

        fun get(context: Context): WeAppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WeAppDatabase::class.java,
                    "weapp_local.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

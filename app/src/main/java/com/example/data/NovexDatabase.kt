package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [MemoryEntity::class, ConversationMessageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class NovexDatabase : RoomDatabase() {
    abstract fun novexDao(): NovexDao

    companion object {
        @Volatile
        private var instance: NovexDatabase? = null

        fun getInstance(context: Context): NovexDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    NovexDatabase::class.java,
                    "novex_memory_db"
                ).fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

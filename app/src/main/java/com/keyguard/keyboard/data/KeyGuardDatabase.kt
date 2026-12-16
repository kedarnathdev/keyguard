package com.keyguard.keyboard.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.keyguard.keyboard.data.dao.LearnedWordDao
import com.keyguard.keyboard.data.entity.LearnedWord

/**
 * Room database for KeyGuard keyboard.
 * Stores learned words and user dictionary for personalized suggestions.
 *
 * Version 2 adds the unique index on `learned_words.word`.
 */
@Database(
    entities = [LearnedWord::class],
    version = 2,
    exportSchema = false
)
abstract class KeyGuardDatabase : RoomDatabase() {

    abstract fun learnedWordDao(): LearnedWordDao

    companion object {
        @Volatile
        private var INSTANCE: KeyGuardDatabase? = null

        private const val DATABASE_NAME = "keyguard_database"

        fun getDatabase(context: Context): KeyGuardDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    KeyGuardDatabase::class.java,
                    DATABASE_NAME
                )
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }

        fun clearInstance() {
            INSTANCE = null
        }
    }
}

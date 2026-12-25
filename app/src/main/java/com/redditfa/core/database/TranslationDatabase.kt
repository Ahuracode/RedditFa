package com.redditfa.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [TranslationEntity::class],
    version = 1,
    exportSchema = true
)
abstract class TranslationDatabase : RoomDatabase() {

    abstract fun translationDao(): TranslationDao

    companion object {
        private const val DATABASE_NAME = "translation_cache.db"

        @Volatile
        private var INSTANCE: TranslationDatabase? = null

        fun getInstance(context: Context): TranslationDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(context: Context): TranslationDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                TranslationDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(*ALL_MIGRATIONS)
                .fallbackToDestructiveMigration()
                .build()
        }

        // Migration strategy: Add migrations here as schema evolves
        // Example for future migrations:
        // val MIGRATION_1_2 = object : Migration(1, 2) {
        //     override fun migrate(db: SupportSQLiteDatabase) {
        //         db.execSQL("ALTER TABLE translations ADD COLUMN newColumn TEXT DEFAULT ''")
        //     }
        // }

        private val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            // Add migrations here as needed, e.g.:
            // MIGRATION_1_2,
            // MIGRATION_2_3
        )
    }
}

package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [MediaItemEntity::class],
    version = 2,
    exportSchema = false
)
abstract class BbaicDatabase : RoomDatabase() {
    abstract fun mediaItemDao(): MediaItemDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN motionClipUriString TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN capturedRollDegrees REAL")
            }
        }

        @Volatile
        private var instance: BbaicDatabase? = null

        fun getInstance(context: Context): BbaicDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BbaicDatabase::class.java,
                    "bbaic_media.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

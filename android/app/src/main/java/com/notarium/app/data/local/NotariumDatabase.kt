package com.notarium.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChapterEntity::class,
        PageEntity::class,
        TodoItemEntity::class,
        DeletedTombstoneEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class NotariumDatabase : RoomDatabase() {
    abstract fun notariumDao(): NotariumDao

    companion object {
        @Volatile
        private var INSTANCE: NotariumDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pages ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): NotariumDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NotariumDatabase::class.java,
                    "notarium.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

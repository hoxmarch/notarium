package com.notarium.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChapterEntity::class,
        PageEntity::class,
        TodoItemEntity::class,
        DeletedTombstoneEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class NotariumDatabase : RoomDatabase() {
    abstract fun notariumDao(): NotariumDao

    companion object {
        @Volatile
        private var INSTANCE: NotariumDatabase? = null

        fun getInstance(context: Context): NotariumDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NotariumDatabase::class.java,
                    "notarium.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

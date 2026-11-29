package com.notarium.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

object ChapterBucket {
    const val ACTIVE = "ACTIVE"
    const val ARCHIVED = "ARCHIVED"
    const val TRASHED = "TRASHED"
}

object PageBucket {
    const val CHAPTER = "CHAPTER"
    const val ARCHIVED = "ARCHIVED"
    const val TRASHED = "TRASHED"
}

@Entity(tableName = "chapters")
data class ChapterEntity(
    @PrimaryKey val id: String,
    val title: String,
    val orderIndex: Int,
    val bucket: String,
    val statusTimestamp: String?,
    val updatedAt: String,
    val dirty: Boolean
)

@Entity(tableName = "pages")
data class PageEntity(
    @PrimaryKey val id: String,
    val chapterId: String?,
    val wrapperId: String?,
    val originalChapterId: String?,
    val originalChapterTitle: String?,
    val title: String,
    val type: String,
    val content: String,
    val orderIndex: Int,
    val pinned: Boolean = false,
    val bucket: String,
    val statusTimestamp: String?,
    val updatedAt: String,
    val dirty: Boolean
)

@Entity(tableName = "todo_items")
data class TodoItemEntity(
    @PrimaryKey val id: String,
    val pageId: String,
    val text: String,
    val done: Boolean,
    val orderIndex: Int,
    val updatedAt: String,
    val dirty: Boolean
)

@Entity(tableName = "deleted_tombstones")
data class DeletedTombstoneEntity(
    @PrimaryKey val id: String,
    val deletedAt: String
)

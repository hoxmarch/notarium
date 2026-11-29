package com.notarium.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface NotariumDao {

    @Query("SELECT * FROM chapters ORDER BY orderIndex ASC")
    suspend fun getAllChapters(): List<ChapterEntity>

    @Query("SELECT * FROM pages ORDER BY orderIndex ASC")
    suspend fun getAllPages(): List<PageEntity>

    @Query("SELECT * FROM todo_items ORDER BY orderIndex ASC")
    suspend fun getAllTodos(): List<TodoItemEntity>

    @Query("SELECT * FROM deleted_tombstones")
    suspend fun getAllTombstones(): List<DeletedTombstoneEntity>

    @Query("SELECT COUNT(*) FROM chapters")
    suspend fun countChapters(): Int

    @Query("SELECT COUNT(*) FROM pages")
    suspend fun countPages(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChapters(chapters: List<ChapterEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<PageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTodos(todos: List<TodoItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTombstones(tombstones: List<DeletedTombstoneEntity>)

    @Query("DELETE FROM chapters")
    suspend fun clearChapters()

    @Query("DELETE FROM pages")
    suspend fun clearPages()

    @Query("DELETE FROM todo_items")
    suspend fun clearTodos()

    @Query("DELETE FROM deleted_tombstones")
    suspend fun clearTombstones()

    @Transaction
    suspend fun replaceAll(
        chapters: List<ChapterEntity>,
        pages: List<PageEntity>,
        todos: List<TodoItemEntity>,
        tombstones: List<DeletedTombstoneEntity>
    ) {
        clearTodos()
        clearPages()
        clearChapters()
        clearTombstones()
        if (chapters.isNotEmpty()) insertChapters(chapters)
        if (pages.isNotEmpty()) insertPages(pages)
        if (todos.isNotEmpty()) insertTodos(todos)
        if (tombstones.isNotEmpty()) insertTombstones(tombstones)
    }
}

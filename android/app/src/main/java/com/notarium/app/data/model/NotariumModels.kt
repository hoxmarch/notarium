package com.notarium.app.data.model

import java.time.Instant
import java.util.UUID

enum class PageType(val wireValue: String) {
    TEXT("text"),
    TODO("todo");

    companion object {
        fun fromWire(value: String?): PageType =
            if (value == "todo") TODO else TEXT
    }
}

object AppVersionInfo {
    const val NAME = "1.1.0"
    const val CODE = 2
}

enum class NotariumThemeMode(val wireValue: String, val label: String) {
    DEFAULT("default", "Teplý krém & Terakota"),
    SAGE("sage", "Šalvěj & Len"),
    PEACH("peach", "Broskvový písek"),
    COCOA("cocoa", "Večerní kakao (tmavý)"),
    OCEAN("ocean", "Oceánská modř"),
    LAVENDER("lavender", "Levandulový neon"),
    MIDNIGHT("midnight", "Půlnoční indigo (tmavý)"),
    EMERALD("emerald", "Smaragdový les (tmavý)");

    companion object {
        fun fromWire(value: String?): NotariumThemeMode =
            entries.firstOrNull { it.wireValue == value } ?: DEFAULT
    }
}

enum class SyncStatus(val label: String) {
    OFFLINE("Offline"),
    SYNCING("Synchronizuji..."),
    SYNCED("Uloženo v trezoru (E2EE)")
}

enum class AppScreen {
    CHAPTERS,
    PAGES,
    EDITOR,
    ARCHIVE,
    TRASH,
    SETTINGS
}

data class TodoItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val done: Boolean = false,
    val order: Int = 0,
    val updatedAt: String = Instant.now().toString(),
    val dirty: Boolean = false
)

data class Page(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val type: PageType = PageType.TEXT,
    val content: String = "",
    val todos: List<TodoItem> = emptyList(),
    val order: Int = 0,
    val pinned: Boolean = false,
    val updatedAt: String = Instant.now().toString(),
    val dirty: Boolean = false
)

data class Chapter(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val pages: List<Page> = emptyList(),
    val order: Int = 0,
    val archivedAt: String? = null,
    val trashedAt: String? = null,
    val updatedAt: String = Instant.now().toString(),
    val dirty: Boolean = false
)

data class WrappedPage(
    val id: String = UUID.randomUUID().toString(),
    val originalChapterId: String?,
    val originalChapterTitle: String,
    val archivedAt: String? = null,
    val trashedAt: String? = null,
    val updatedAt: String = Instant.now().toString(),
    val dirty: Boolean = false,
    val page: Page
)

data class DeletedTombstone(
    val id: String,
    val deletedAt: String
)

const val EPOCH_ZERO_ISO = "1970-01-01T00:00:00Z"

data class NotariumData(
    val schemaVersion: Int = 1,
    val updatedAt: String = EPOCH_ZERO_ISO,
    val theme: NotariumThemeMode = NotariumThemeMode.DEFAULT,
    val themeDirty: Boolean = false,
    val chapters: List<Chapter> = emptyList(),
    val archivedChapters: List<Chapter> = emptyList(),
    val archivedPages: List<WrappedPage> = emptyList(),
    val trashedChapters: List<Chapter> = emptyList(),
    val trashedPages: List<WrappedPage> = emptyList(),
    val deletedIds: List<DeletedTombstone> = emptyList()
) {
    fun isEmpty(): Boolean =
        chapters.isEmpty() &&
            archivedChapters.isEmpty() &&
            archivedPages.isEmpty() &&
            trashedChapters.isEmpty() &&
            trashedPages.isEmpty() &&
            deletedIds.isEmpty()

    fun hasDirtyChanges(): Boolean =
        themeDirty ||
            chapters.any { c -> c.dirty || c.pages.any { p -> p.dirty || p.todos.any { it.dirty } } } ||
            archivedChapters.any { it.dirty } ||
            archivedPages.any { it.dirty || it.page.dirty } ||
            trashedChapters.any { it.dirty } ||
            trashedPages.any { it.dirty || it.page.dirty }
}

fun parseIsoMillis(iso: String?): Long {
    if (iso.isNullOrBlank()) return 0L
    return try {
        Instant.parse(iso).toEpochMilli()
    } catch (_: Exception) {
        0L
    }
}

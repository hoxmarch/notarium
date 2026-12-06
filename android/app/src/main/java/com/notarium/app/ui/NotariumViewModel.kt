package com.notarium.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.notarium.app.data.NotariumRepository
import com.notarium.app.data.json.NotariumJsonCodec
import com.notarium.app.data.model.AppScreen
import com.notarium.app.data.model.Chapter
import com.notarium.app.data.model.DeletedTombstone
import com.notarium.app.data.model.NotariumData
import com.notarium.app.data.model.NotariumThemeMode
import com.notarium.app.data.model.Page
import com.notarium.app.data.model.PageType
import com.notarium.app.data.model.SyncStatus
import com.notarium.app.data.model.TodoItem
import com.notarium.app.data.model.WrappedPage
import com.notarium.app.data.sync.NotariumMerger
import com.notarium.app.data.sync.VaultConfig
import com.notarium.app.data.sync.VaultCredentials
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

data class NotariumUiState(
    val isLoaded: Boolean = false,
    val data: NotariumData = NotariumData(),
    val uiScale: Float = 1.0f,
    val screen: AppScreen = AppScreen.CHAPTERS,
    val activeChapterId: String? = null,
    val activePageId: String? = null,
    val syncStatus: SyncStatus = SyncStatus.OFFLINE,
    val vaultConnected: Boolean = false,
    val vaultRepo: String = VaultConfig.DEFAULT_REPO,
    val vaultToken: String = "",
    val vaultPassphrase: String = "",
    val cloudInitialized: Boolean = false,
    val syncMessage: String? = null,
    val feedbackMessage: String? = null
) {
    val isEditingLocked: Boolean
        get() = isLoaded && !cloudInitialized && data.isEmpty()

    val activeChapter: Chapter?
        get() = data.chapters.firstOrNull { it.id == activeChapterId }

    val activePage: Page?
        get() = activeChapter?.pages?.firstOrNull { it.id == activePageId }

    val archiveCount: Int
        get() = data.archivedChapters.size + data.archivedPages.size

    val trashCount: Int
        get() = data.trashedChapters.size + data.trashedPages.size
}

class NotariumViewModel(application: Application) : AndroidViewModel(application) {

    val repository = NotariumRepository(application)

    private val _uiState = MutableStateFlow(NotariumUiState())
    val uiState: StateFlow<NotariumUiState> = _uiState.asStateFlow()

    private val localEditVersion = AtomicLong(0L)
    private var isSyncing: Boolean = false
    private var followUpSyncNeeded: Boolean = false
    private var debounceSyncJob: Job? = null

    init {
        viewModelScope.launch {
            val (data, prefs) = repository.loadInitialData()
            val provider = repository.vaultProvider
            val initialStatus = if (provider.isOnline() && provider.isAuthenticated()) {
                SyncStatus.SYNCED
            } else {
                SyncStatus.OFFLINE
            }
            _uiState.value = NotariumUiState(
                isLoaded = true,
                data = data,
                uiScale = prefs.uiScale,
                screen = AppScreen.CHAPTERS,
                activeChapterId = data.chapters.firstOrNull()?.id,
                activePageId = data.chapters.firstOrNull()?.pages?.firstOrNull()?.id,
                syncStatus = initialStatus,
                vaultConnected = prefs.vaultCredentials.isReady,
                vaultRepo = prefs.vaultRepo,
                vaultToken = prefs.vaultToken,
                vaultPassphrase = prefs.vaultPassphrase,
                cloudInitialized = prefs.cloudInitialized || !data.isEmpty(),
                syncMessage = if (initialStatus == SyncStatus.OFFLINE) {
                    if (!provider.isAuthenticated()) "Nepřipojeno k trezoru – připojte GitHub trezor pro stažení zálohy." else "Offline režim"
                } else {
                    "Synchronizováno s šifrovaným GitHub trezorem (E2EE)"
                }
            )
            if (provider.isOnline() && provider.isAuthenticated()) {
                syncNow()
            }
        }
    }

    private fun nowIso(): String = Instant.now().toString()

    private fun updateData(
        transform: (NotariumData) -> NotariumData,
        afterState: (NotariumUiState) -> NotariumUiState = { it }
    ) {
        localEditVersion.incrementAndGet()
        var persistedData: NotariumData? = null
        _uiState.update { current ->
            val updated = transform(current.data).copy(updatedAt = nowIso())
            persistedData = updated
            afterState(current.copy(data = updated))
        }
        persistedData?.let { toSave ->
            viewModelScope.launch {
                repository.saveLocal(toSave)
            }
        }
        if (isSyncing) {
            followUpSyncNeeded = true
        }
        scheduleSync()
    }

    private fun scheduleSync(delayMs: Long = 1500L) {
        val provider = repository.vaultProvider
        if (!provider.isOnline() || !provider.isAuthenticated()) {
            _uiState.update {
                it.copy(
                    syncStatus = SyncStatus.OFFLINE,
                    syncMessage = if (!provider.isOnline()) {
                        "Offline – změny jsou uloženy v lokální databázi Room."
                    } else {
                        "GitHub trezor není připojen – změny jsou uloženy lokálně."
                    }
                )
            }
            return
        }

        debounceSyncJob?.cancel()
        debounceSyncJob = viewModelScope.launch {
            delay(delayMs)
            syncNow()
        }
    }

    fun syncNow(rollbackOnFailure: Boolean = false, manual: Boolean = false) {
        viewModelScope.launch {
            val provider = repository.vaultProvider
            if (!provider.isOnline() || !provider.isAuthenticated()) {
                val offlineMsg = if (!provider.isOnline()) {
                    "Offline režim – čeká se na připojení."
                } else {
                    "Připojte šifrovaný GitHub trezor v Nastavení."
                }
                _uiState.update {
                    it.copy(
                        syncStatus = SyncStatus.OFFLINE,
                        syncMessage = offlineMsg,
                        feedbackMessage = if (manual) offlineMsg else it.feedbackMessage
                    )
                }
                return@launch
            }

            if (isSyncing) {
                if (manual) followUpSyncNeeded = true
                return@launch
            }

            isSyncing = true
            followUpSyncNeeded = false
            _uiState.update {
                it.copy(
                    syncStatus = SyncStatus.SYNCING,
                    syncMessage = "Stahuji, dešifruji a synchronizuji s GitHub trezorem..."
                )
            }

            try {
                val result = repository.syncLive {
                    val live = _uiState.value
                    Triple(live.data, live.cloudInitialized, localEditVersion.get())
                }
                result.fold(
                    onSuccess = { outcome ->
                        var dataToPersist: NotariumData? = null
                        _uiState.update { st ->
                            // Krok D: Kontrola, zda uživatel provedl další úpravy během odesílání (writeRemoteData)
                            val editedMidPush = localEditVersion.get() != outcome.mergeVersion
                            val finalData = if (!editedMidPush) {
                                outcome.mergedForPush
                            } else {
                                // NIKDY nepřepíšeme rozpracované úpravy starším payloadem:
                                // sloučíme serverová data do ŽIVÉHO stavu se zachováním všech dirty úprav!
                                followUpSyncNeeded = true
                                NotariumMerger.merge(st.data, outcome.remoteData, preserveLocalDirty = true)
                            }
                            dataToPersist = finalData

                            val activeChapId = st.activeChapterId?.takeIf { id -> finalData.chapters.any { it.id == id } }
                                ?: finalData.chapters.firstOrNull()?.id
                            val activeChap = finalData.chapters.firstOrNull { it.id == activeChapId }
                            val activePageId = st.activePageId?.takeIf { id -> activeChap?.pages?.any { it.id == id } == true }
                                ?: activeChap?.pages?.firstOrNull()?.id

                            st.copy(
                                data = finalData,
                                activeChapterId = activeChapId,
                                activePageId = activePageId,
                                cloudInitialized = true,
                                vaultConnected = true,
                                syncStatus = if (editedMidPush) SyncStatus.SYNCING else SyncStatus.SYNCED,
                                syncMessage = if (editedMidPush) {
                                    "Nové lokální úpravy zachovány – dokončuji synchronizaci..."
                                } else {
                                    "Zašifrováno a uloženo v trezoru (${st.vaultRepo})"
                                },
                                feedbackMessage = if (manual && !editedMidPush) "Synchronizováno s trezorem." else st.feedbackMessage
                            )
                        }
                        dataToPersist?.let { repository.saveLocal(it) }
                    },
                    onFailure = { err ->
                        val errMsg = err.message ?: ""
                        if (rollbackOnFailure) {
                            repository.clearVaultCredentials()
                        }
                        val uiMsg = if (errMsg.isNotBlank() && errMsg != "OFFLINE" && errMsg != "OFFLINE_OR_UNAUTH") {
                            "Chyba synchronizace: $errMsg"
                        } else {
                            "Synchronizace se nezdařila – data zůstávají lokálně."
                        }
                        _uiState.update {
                            it.copy(
                                vaultConnected = if (rollbackOnFailure) false else it.vaultConnected,
                                syncStatus = SyncStatus.OFFLINE,
                                syncMessage = uiMsg,
                                feedbackMessage = if (manual) uiMsg else it.feedbackMessage
                            )
                        }
                    }
                )
            } finally {
                isSyncing = false
                if (followUpSyncNeeded && provider.isOnline() && provider.isAuthenticated()) {
                    followUpSyncNeeded = false
                    scheduleSync(delayMs = 600L)
                }
            }
        }
    }

    // --- Navigace ---
    fun navigateTo(screen: AppScreen) {
        _uiState.update { it.copy(screen = screen) }
    }

    fun openChapter(chapterId: String) {
        _uiState.update { it.copy(activeChapterId = chapterId, screen = AppScreen.PAGES) }
    }

    fun openPage(pageId: String) {
        _uiState.update { it.copy(activePageId = pageId, screen = AppScreen.EDITOR) }
    }

    fun navigateBack() {
        _uiState.update { st ->
            when (st.screen) {
                AppScreen.EDITOR -> st.copy(screen = AppScreen.PAGES)
                AppScreen.PAGES -> st.copy(screen = AppScreen.CHAPTERS)
                else -> st
            }
        }
    }

    // --- Kapitoly ---
    fun unlockWithoutCloud() {
        _uiState.update { it.copy(cloudInitialized = true) }
        viewModelScope.launch {
            repository.prefs.markCloudInitialized()
        }
    }

    fun createChapter(title: String) {
        if (_uiState.value.isEditingLocked) return
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        val ts = nowIso()
        val newChap = Chapter(
            id = UUID.randomUUID().toString(),
            title = trimmed,
            pages = emptyList(),
            order = _uiState.value.data.chapters.size,
            updatedAt = ts,
            dirty = true
        )
        updateData(
            transform = { d -> d.copy(chapters = d.chapters + newChap) },
            afterState = { st -> st.copy(activeChapterId = newChap.id, screen = AppScreen.PAGES) }
        )
    }

    fun renameChapter(chapterId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        val ts = nowIso()
        updateData(transform = { d ->
            d.copy(chapters = d.chapters.map { c ->
                if (c.id == chapterId) c.copy(title = trimmed, updatedAt = ts, dirty = true) else c
            })
        })
    }

    fun moveChapter(chapterId: String, delta: Int) {
        val list = _uiState.value.data.chapters.toMutableList()
        val idx = list.indexOfFirst { it.id == chapterId }
        val target = idx + delta
        if (idx == -1 || target !in list.indices) return
        val item = list.removeAt(idx)
        list.add(target, item)
        val ts = nowIso()
        val reordered = list.mapIndexed { i, c -> c.copy(order = i, updatedAt = ts, dirty = true) }
        updateData(transform = { it.copy(chapters = reordered) })
    }

    fun archiveChapter(chapterId: String) {
        val ts = nowIso()
        updateData(
            transform = { d ->
                val chap = d.chapters.firstOrNull { it.id == chapterId } ?: return@updateData d
                d.copy(
                    chapters = d.chapters.filterNot { it.id == chapterId },
                    archivedChapters = listOf(chap.copy(archivedAt = ts, updatedAt = ts, dirty = true)) + d.archivedChapters
                )
            },
            afterState = { st ->
                if (st.activeChapterId == chapterId) {
                    st.copy(screen = AppScreen.CHAPTERS, activeChapterId = st.data.chapters.firstOrNull()?.id)
                } else st
            }
        )
    }

    fun trashChapter(chapterId: String) {
        val ts = nowIso()
        updateData(
            transform = { d ->
                val chap = d.chapters.firstOrNull { it.id == chapterId } ?: return@updateData d
                d.copy(
                    chapters = d.chapters.filterNot { it.id == chapterId },
                    trashedChapters = listOf(chap.copy(trashedAt = ts, updatedAt = ts, dirty = true)) + d.trashedChapters
                )
            },
            afterState = { st ->
                if (st.activeChapterId == chapterId) {
                    st.copy(screen = AppScreen.CHAPTERS, activeChapterId = st.data.chapters.firstOrNull()?.id)
                } else st
            }
        )
    }

    // --- Stránky ---
    fun createPageInActiveChapter() {
        if (_uiState.value.isEditingLocked) return
        val chapId = _uiState.value.activeChapterId ?: return
        val ts = nowIso()
        val newPage = Page(
            id = UUID.randomUUID().toString(),
            title = "Nová poznámka",
            type = PageType.TEXT,
            content = "",
            todos = emptyList(),
            order = 0,
            updatedAt = ts,
            dirty = true
        )
        updateData(
            transform = { d ->
                d.copy(chapters = d.chapters.map { c ->
                    if (c.id == chapId) {
                        val updatedPages = insertPageRespectingPin(c.pages, newPage)
                        c.copy(pages = updatedPages, updatedAt = ts, dirty = true)
                    } else c
                })
            },
            afterState = { st -> st.copy(activePageId = newPage.id, screen = AppScreen.EDITOR) }
        )
    }

    fun updateActivePageTitle(newTitle: String) {
        val chapId = _uiState.value.activeChapterId ?: return
        val pageId = _uiState.value.activePageId ?: return
        val ts = nowIso()
        updatePage(chapId, pageId, ts) { it.copy(title = newTitle, updatedAt = ts, dirty = true) }
    }

    fun updateActivePageContent(newContent: String) {
        val chapId = _uiState.value.activeChapterId ?: return
        val pageId = _uiState.value.activePageId ?: return
        val ts = nowIso()
        updatePage(chapId, pageId, ts) { it.copy(content = newContent, updatedAt = ts, dirty = true) }
    }

    fun setActivePageType(newType: PageType) {
        val chapId = _uiState.value.activeChapterId ?: return
        val pageId = _uiState.value.activePageId ?: return
        val ts = nowIso()
        updatePage(chapId, pageId, ts) { p ->
            if (p.type == newType) return@updatePage p
            if (newType == PageType.TEXT) {
                val convertedText = if (p.content.isBlank() && p.todos.isNotEmpty()) {
                    p.todos.joinToString("\n") { (if (it.done) "✓ " else "• ") + it.text }
                } else p.content
                p.copy(type = PageType.TEXT, content = convertedText, updatedAt = ts, dirty = true)
            } else {
                val convertedTodos = if (p.todos.isEmpty() && p.content.isNotBlank()) {
                    p.content.lines().map { it.trim() }.filter { it.isNotEmpty() }.mapIndexed { i, line ->
                        TodoItem(
                            id = UUID.randomUUID().toString(),
                            text = line.replace(Regex("^[•\\-*✓]\\s*"), ""),
                            done = line.startsWith("✓"),
                            order = i,
                            updatedAt = ts,
                            dirty = true
                        )
                    }
                } else p.todos
                p.copy(type = PageType.TODO, todos = convertedTodos, updatedAt = ts, dirty = true)
            }
        }
    }

    fun addTodoToActivePage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val chapId = _uiState.value.activeChapterId ?: return
        val pageId = _uiState.value.activePageId ?: return
        val ts = nowIso()
        updatePage(chapId, pageId, ts) { p ->
            val newItem = TodoItem(
                id = UUID.randomUUID().toString(),
                text = trimmed,
                done = false,
                order = p.todos.size,
                updatedAt = ts,
                dirty = true
            )
            p.copy(todos = p.todos + newItem, updatedAt = ts, dirty = true)
        }
    }

    fun toggleTodo(todoId: String) {
        val chapId = _uiState.value.activeChapterId ?: return
        val pageId = _uiState.value.activePageId ?: return
        val ts = nowIso()
        updatePage(chapId, pageId, ts) { p ->
            p.copy(
                todos = p.todos.map { t ->
                    if (t.id == todoId) t.copy(done = !t.done, updatedAt = ts, dirty = true) else t
                },
                updatedAt = ts,
                dirty = true
            )
        }
    }

    fun updateTodoText(todoId: String, newText: String) {
        val chapId = _uiState.value.activeChapterId ?: return
        val pageId = _uiState.value.activePageId ?: return
        val ts = nowIso()
        updatePage(chapId, pageId, ts) { p ->
            p.copy(
                todos = p.todos.map { t ->
                    if (t.id == todoId) t.copy(text = newText, updatedAt = ts, dirty = true) else t
                },
                updatedAt = ts,
                dirty = true
            )
        }
    }

    fun moveTodo(todoId: String, delta: Int) {
        val chapId = _uiState.value.activeChapterId ?: return
        val pageId = _uiState.value.activePageId ?: return
        val ts = nowIso()
        updatePage(chapId, pageId, ts) { p ->
            val list = p.todos.toMutableList()
            val idx = list.indexOfFirst { it.id == todoId }
            val target = idx + delta
            if (idx == -1 || target !in list.indices) return@updatePage p
            val moved = list.removeAt(idx)
            list.add(target, moved)
            p.copy(
                todos = list.mapIndexed { i, t -> t.copy(order = i, updatedAt = ts, dirty = true) },
                updatedAt = ts,
                dirty = true
            )
        }
    }

    fun deleteTodo(todoId: String) {
        val chapId = _uiState.value.activeChapterId ?: return
        val pageId = _uiState.value.activePageId ?: return
        val ts = nowIso()
        updatePage(chapId, pageId, ts) { p ->
            p.copy(
                todos = p.todos.filterNot { it.id == todoId }.mapIndexed { i, t -> t.copy(order = i) },
                updatedAt = ts,
                dirty = true
            )
        }
    }

    fun togglePinPage(chapterId: String, pageId: String) {
        val ts = nowIso()
        var nowPinned = false
        updateData(
            transform = { d ->
                d.copy(chapters = d.chapters.map { c ->
                    if (c.id != chapterId) c else {
                        val target = c.pages.firstOrNull { it.id == pageId } ?: return@map c
                        nowPinned = !target.pinned
                        val updatedList = c.pages.map { p ->
                            when {
                                p.id == pageId -> p.copy(pinned = nowPinned, updatedAt = ts, dirty = true)
                                nowPinned && p.pinned -> p.copy(pinned = false, updatedAt = ts, dirty = true)
                                else -> p
                            }
                        }
                        val ordered = (updatedList.filter { it.pinned } + updatedList.filterNot { it.pinned })
                            .mapIndexed { i, p -> p.copy(order = i) }
                        c.copy(pages = ordered, updatedAt = ts, dirty = true)
                    }
                })
            },
            afterState = { st ->
                st.copy(feedbackMessage = if (nowPinned) "Poznámka připnuta na první pozici." else "Poznámka odepnuta.")
            }
        )
    }

    fun movePage(chapterId: String, pageId: String, delta: Int) {
        val ts = nowIso()
        updateData(transform = { d ->
            d.copy(chapters = d.chapters.map { c ->
                if (c.id != chapterId) c else {
                    val list = c.pages.toMutableList()
                    val idx = list.indexOfFirst { it.id == pageId }
                    val target = idx + delta
                    val hasPinnedFirst = list.firstOrNull()?.pinned == true
                    if (idx == -1 || target !in list.indices) c
                    else if (list[idx].pinned || (hasPinnedFirst && target == 0)) c
                    else {
                        val moved = list.removeAt(idx)
                        list.add(target, moved)
                        c.copy(
                            pages = list.mapIndexed { i, p -> p.copy(order = i, updatedAt = ts, dirty = true) },
                            updatedAt = ts,
                            dirty = true
                        )
                    }
                }
            })
        })
    }

    fun copyPage(sourceChapterId: String, sourcePageId: String, targetChapterId: String) {
        val srcChap = _uiState.value.data.chapters.firstOrNull { it.id == sourceChapterId } ?: return
        val srcPage = srcChap.pages.firstOrNull { it.id == sourcePageId } ?: return
        val ts = nowIso()
        val cloned = Page(
            id = UUID.randomUUID().toString(),
            title = "${srcPage.title.ifBlank { "Bez názvu" }} (kopie)",
            type = srcPage.type,
            content = srcPage.content,
            todos = srcPage.todos.mapIndexed { i, t ->
                TodoItem(UUID.randomUUID().toString(), t.text, t.done, i, ts, true)
            },
            order = 0,
            pinned = false,
            updatedAt = ts,
            dirty = true
        )
        updateData(
            transform = { d ->
                d.copy(chapters = d.chapters.map { c ->
                    if (c.id == targetChapterId) {
                        val nextPages = insertPageRespectingPin(c.pages, cloned)
                        c.copy(pages = nextPages, updatedAt = ts, dirty = true)
                    } else c
                })
            },
            afterState = { st ->
                st.copy(feedbackMessage = "Stránka byla zkopírována.")
            }
        )
    }

    fun archivePage(chapterId: String, pageId: String) {
        val ts = nowIso()
        updateData(
            transform = { d ->
                val chap = d.chapters.firstOrNull { it.id == chapterId } ?: return@updateData d
                val page = chap.pages.firstOrNull { it.id == pageId } ?: return@updateData d
                val wrapped = WrappedPage(
                    id = UUID.randomUUID().toString(),
                    originalChapterId = chap.id,
                    originalChapterTitle = chap.title,
                    archivedAt = ts,
                    updatedAt = ts,
                    dirty = true,
                    page = page.copy(updatedAt = ts, dirty = true)
                )
                d.copy(
                    chapters = d.chapters.map { c ->
                        if (c.id == chapterId) c.copy(pages = c.pages.filterNot { it.id == pageId }, updatedAt = ts, dirty = true) else c
                    },
                    archivedPages = listOf(wrapped) + d.archivedPages
                )
            },
            afterState = { st ->
                if (st.screen == AppScreen.EDITOR && st.activePageId == pageId) {
                    st.copy(screen = AppScreen.PAGES, activePageId = null)
                } else st
            }
        )
    }

    fun trashPage(chapterId: String, pageId: String) {
        val ts = nowIso()
        updateData(
            transform = { d ->
                val chap = d.chapters.firstOrNull { it.id == chapterId } ?: return@updateData d
                val page = chap.pages.firstOrNull { it.id == pageId } ?: return@updateData d
                val wrapped = WrappedPage(
                    id = UUID.randomUUID().toString(),
                    originalChapterId = chap.id,
                    originalChapterTitle = chap.title,
                    trashedAt = ts,
                    updatedAt = ts,
                    dirty = true,
                    page = page.copy(updatedAt = ts, dirty = true)
                )
                d.copy(
                    chapters = d.chapters.map { c ->
                        if (c.id == chapterId) c.copy(pages = c.pages.filterNot { it.id == pageId }, updatedAt = ts, dirty = true) else c
                    },
                    trashedPages = listOf(wrapped) + d.trashedPages
                )
            },
            afterState = { st ->
                if (st.screen == AppScreen.EDITOR && st.activePageId == pageId) {
                    st.copy(screen = AppScreen.PAGES, activePageId = null)
                } else st
            }
        )
    }

    // --- Archiv & Koš ---
    fun restoreArchivedChapter(chapterId: String) {
        val ts = nowIso()
        updateData(transform = { d ->
            val chap = d.archivedChapters.firstOrNull { it.id == chapterId } ?: return@updateData d
            d.copy(
                archivedChapters = d.archivedChapters.filterNot { it.id == chapterId },
                chapters = d.chapters + chap.copy(archivedAt = null, order = d.chapters.size, updatedAt = ts, dirty = true)
            )
        })
    }

    fun moveArchivedChapterToTrash(chapterId: String) {
        val ts = nowIso()
        updateData(transform = { d ->
            val chap = d.archivedChapters.firstOrNull { it.id == chapterId } ?: return@updateData d
            d.copy(
                archivedChapters = d.archivedChapters.filterNot { it.id == chapterId },
                trashedChapters = listOf(chap.copy(archivedAt = null, trashedAt = ts, updatedAt = ts, dirty = true)) + d.trashedChapters
            )
        })
    }

    fun restoreArchivedPage(wrapperId: String) {
        val ts = nowIso()
        updateData(transform = { d ->
            val entry = d.archivedPages.firstOrNull { it.id == wrapperId } ?: return@updateData d
            restoreWrappedPageInto(d.copy(archivedPages = d.archivedPages.filterNot { it.id == wrapperId }), entry, ts)
        })
    }

    fun moveArchivedPageToTrash(wrapperId: String) {
        val ts = nowIso()
        updateData(transform = { d ->
            val entry = d.archivedPages.firstOrNull { it.id == wrapperId } ?: return@updateData d
            d.copy(
                archivedPages = d.archivedPages.filterNot { it.id == wrapperId },
                trashedPages = listOf(entry.copy(archivedAt = null, trashedAt = ts, updatedAt = ts, dirty = true)) + d.trashedPages
            )
        })
    }

    fun restoreTrashedChapter(chapterId: String) {
        val ts = nowIso()
        updateData(transform = { d ->
            val chap = d.trashedChapters.firstOrNull { it.id == chapterId } ?: return@updateData d
            d.copy(
                trashedChapters = d.trashedChapters.filterNot { it.id == chapterId },
                chapters = d.chapters + chap.copy(trashedAt = null, order = d.chapters.size, updatedAt = ts, dirty = true)
            )
        })
    }

    fun deleteTrashedChapterPermanently(chapterId: String) {
        val ts = nowIso()
        updateData(transform = { d ->
            val chap = d.trashedChapters.firstOrNull { it.id == chapterId } ?: return@updateData d
            val newTombstones = listOf(DeletedTombstone(chap.id, ts)) + chap.pages.map { DeletedTombstone(it.id, ts) }
            d.copy(
                trashedChapters = d.trashedChapters.filterNot { it.id == chapterId },
                deletedIds = d.deletedIds + newTombstones
            )
        })
    }

    fun restoreTrashedPage(wrapperId: String) {
        val ts = nowIso()
        updateData(transform = { d ->
            val entry = d.trashedPages.firstOrNull { it.id == wrapperId } ?: return@updateData d
            restoreWrappedPageInto(d.copy(trashedPages = d.trashedPages.filterNot { it.id == wrapperId }), entry, ts)
        })
    }

    fun deleteTrashedPagePermanently(wrapperId: String) {
        val ts = nowIso()
        updateData(transform = { d ->
            val entry = d.trashedPages.firstOrNull { it.id == wrapperId } ?: return@updateData d
            d.copy(
                trashedPages = d.trashedPages.filterNot { it.id == wrapperId },
                deletedIds = d.deletedIds + DeletedTombstone(entry.page.id, ts)
            )
        })
    }

    fun emptyTrash() {
        val ts = nowIso()
        updateData(transform = { d ->
            val chapTombstones = d.trashedChapters.flatMap { c ->
                listOf(DeletedTombstone(c.id, ts)) + c.pages.map { DeletedTombstone(it.id, ts) }
            }
            val pageTombstones = d.trashedPages.map { DeletedTombstone(it.page.id, ts) }
            d.copy(
                trashedChapters = emptyList(),
                trashedPages = emptyList(),
                deletedIds = d.deletedIds + chapTombstones + pageTombstones
            )
        })
    }

    // --- Nastavení: Téma, Zvětšení, Sync, Export, Import, Reset ---
    fun selectTheme(mode: NotariumThemeMode) {
        updateData(transform = { it.copy(theme = mode, themeDirty = true) })
    }

    fun setUiScale(scale: Float) {
        val clamped = (Math.round(scale.coerceIn(0.85f, 1.40f) * 20f) / 20f)
        _uiState.update { it.copy(uiScale = clamped) }
        viewModelScope.launch {
            repository.prefs.setUiScale(clamped)
        }
    }

    fun connectVault(repoRaw: String, tokenRaw: String, passphraseRaw: String, rollbackOnFailure: Boolean = false) {
        val cleanRepo = VaultConfig.normalizeRepo(repoRaw)
        val cleanToken = tokenRaw.trim()
        if (!VaultConfig.isValidRepo(cleanRepo)) {
            _uiState.update {
                it.copy(syncStatus = SyncStatus.OFFLINE, syncMessage = "Zadejte platný repozitář (např. hoxmarch/vault-notarium).")
            }
            return
        }
        if (cleanToken.isBlank()) {
            _uiState.update {
                it.copy(syncStatus = SyncStatus.OFFLINE, syncMessage = "Zadejte GitHub Personal Access Token.")
            }
            return
        }
        if (passphraseRaw.isBlank()) {
            _uiState.update {
                it.copy(syncStatus = SyncStatus.OFFLINE, syncMessage = "Zadejte šifrovací heslo (E2EE passphrase).")
            }
            return
        }

        val creds = VaultCredentials(repo = cleanRepo, token = cleanToken, passphrase = passphraseRaw)
        _uiState.update {
            it.copy(
                vaultConnected = true,
                vaultRepo = cleanRepo,
                vaultToken = cleanToken,
                vaultPassphrase = passphraseRaw,
                syncStatus = SyncStatus.SYNCING,
                syncMessage = "Připojuji se k trezoru $cleanRepo a dešifruji zálohu..."
            )
        }
        viewModelScope.launch {
            repository.setVaultCredentials(creds)
            syncNow(rollbackOnFailure = rollbackOnFailure)
        }
    }

    fun disconnectVault() {
        _uiState.update {
            it.copy(
                vaultConnected = false,
                vaultToken = "",
                vaultPassphrase = "",
                syncStatus = SyncStatus.OFFLINE,
                syncMessage = "Odpojeno od GitHub trezoru."
            )
        }
        viewModelScope.launch {
            repository.clearVaultCredentials()
        }
    }

    fun exportJsonString(): String = NotariumJsonCodec.encode(_uiState.value.data)

    fun importJsonString(raw: String): Result<Unit> {
        return runCatching {
            val decoded = NotariumJsonCodec.decode(raw)
            val ts = nowIso()
            val dirtyImported = decoded.copy(
                updatedAt = ts,
                chapters = decoded.chapters.map { c ->
                    c.copy(updatedAt = ts, dirty = true, pages = c.pages.map { p -> p.copy(updatedAt = ts, dirty = true) })
                }
            )
            updateData(
                transform = { dirtyImported },
                afterState = { st ->
                    st.copy(
                        cloudInitialized = true,
                        activeChapterId = dirtyImported.chapters.firstOrNull()?.id,
                        activePageId = dirtyImported.chapters.firstOrNull()?.pages?.firstOrNull()?.id,
                        feedbackMessage = "Data byla úspěšně importována."
                    )
                }
            )
            viewModelScope.launch { repository.prefs.markCloudInitialized() }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    private fun updatePage(chapId: String, pageId: String, ts: String, transform: (Page) -> Page) {
        updateData(transform = { d ->
            d.copy(chapters = d.chapters.map { c ->
                if (c.id != chapId) c else c.copy(
                    pages = c.pages.map { p -> if (p.id == pageId) transform(p) else p },
                    updatedAt = ts,
                    dirty = true
                )
            })
        })
    }

    private fun insertPageRespectingPin(existing: List<Page>, newPage: Page): List<Page> {
        val pinned = existing.filter { it.pinned }
        val unpinned = existing.filterNot { it.pinned }
        val inserted = if (newPage.pinned && pinned.isEmpty()) {
            listOf(newPage) + unpinned
        } else {
            val sanitized = if (newPage.pinned && pinned.isNotEmpty()) newPage.copy(pinned = false) else newPage
            pinned + listOf(sanitized) + unpinned
        }
        return inserted.mapIndexed { i, p -> p.copy(order = i) }
    }

    private fun restoreWrappedPageInto(data: NotariumData, entry: WrappedPage, ts: String): NotariumData {
        val restoredPage = entry.page.copy(updatedAt = ts, dirty = true)
        val existingIdx = data.chapters.indexOfFirst { it.id == entry.originalChapterId }
            .takeIf { it >= 0 }
            ?: data.chapters.indexOfFirst { it.title == entry.originalChapterTitle }

        return if (existingIdx >= 0) {
            data.copy(chapters = data.chapters.mapIndexed { idx, c ->
                if (idx != existingIdx) c else {
                    val nextPages = insertPageRespectingPin(c.pages, restoredPage)
                    c.copy(pages = nextPages, updatedAt = ts, dirty = true)
                }
            })
        } else {
            val recreated = Chapter(
                id = entry.originalChapterId ?: UUID.randomUUID().toString(),
                title = entry.originalChapterTitle.ifBlank { "Obnovené poznámky" },
                pages = listOf(restoredPage.copy(order = 0)),
                order = data.chapters.size,
                updatedAt = ts,
                dirty = true
            )
            data.copy(chapters = data.chapters + recreated)
        }
    }
}

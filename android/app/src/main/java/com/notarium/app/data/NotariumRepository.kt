package com.notarium.app.data

import android.content.Context
import com.notarium.app.data.local.AppPreferences
import com.notarium.app.data.local.ChapterBucket
import com.notarium.app.data.local.ChapterEntity
import com.notarium.app.data.local.DeletedTombstoneEntity
import com.notarium.app.data.local.NotariumDatabase
import com.notarium.app.data.local.PageBucket
import com.notarium.app.data.local.PageEntity
import com.notarium.app.data.local.PreferencesRepository
import com.notarium.app.data.local.TodoItemEntity
import com.notarium.app.data.model.Chapter
import com.notarium.app.data.model.DeletedTombstone
import com.notarium.app.data.model.EPOCH_ZERO_ISO
import com.notarium.app.data.model.NotariumData
import com.notarium.app.data.model.NotariumThemeMode
import com.notarium.app.data.model.Page
import com.notarium.app.data.model.PageType
import com.notarium.app.data.model.TodoItem
import com.notarium.app.data.model.WrappedPage
import com.notarium.app.data.sync.GitHubVaultStorageProvider
import com.notarium.app.data.sync.NotariumMerger
import com.notarium.app.data.sync.SyncConflictException
import com.notarium.app.data.sync.VaultCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

class NotariumRepository(context: Context) {

    private val db = NotariumDatabase.getInstance(context)
    private val dao = db.notariumDao()
    val prefs = PreferencesRepository(context)

    @Volatile
    private var cachedVaultCredentials: VaultCredentials = VaultCredentials()

    val vaultProvider = GitHubVaultStorageProvider(context) { cachedVaultCredentials }

    suspend fun loadInitialData(): Pair<NotariumData, AppPreferences> = withContext(Dispatchers.IO) {
        var currentPrefs = prefs.current()
        cachedVaultCredentials = currentPrefs.vaultCredentials

        val existingCount = dao.countChapters() + dao.countPages()
        val data = if (existingCount == 0) {
            if (!currentPrefs.initialized) prefs.markInitialized()
            NotariumData(
                schemaVersion = 1,
                updatedAt = EPOCH_ZERO_ISO,
                theme = currentPrefs.theme
            )
        } else {
            if (!currentPrefs.cloudInitialized) {
                prefs.markCloudInitialized()
                currentPrefs = currentPrefs.copy(cloudInitialized = true)
            }
            loadFromRoom(currentPrefs.theme)
        }
        data to currentPrefs
    }

    suspend fun saveLocal(data: NotariumData) = withContext(Dispatchers.IO) {
        saveToRoom(data)
        prefs.setTheme(data.theme)
    }

    suspend fun setVaultCredentials(creds: VaultCredentials) {
        cachedVaultCredentials = creds
        vaultProvider.clearCachedSha()
        prefs.setVaultCredentials(creds)
    }

    suspend fun clearVaultCredentials() {
        cachedVaultCredentials = VaultCredentials(repo = cachedVaultCredentials.repo)
        vaultProvider.clearCachedSha()
        prefs.clearVaultCredentials()
    }

    data class SyncOutcome(
        val mergedForPush: NotariumData,
        val remoteData: NotariumData?,
        val mergeVersion: Long,
        val adoptedRemoteOnly: Boolean
    )

    suspend fun syncLive(
        getLiveState: () -> Triple<NotariumData, Boolean, Long>
    ): Result<SyncOutcome> =
        withContext(Dispatchers.IO) {
            if (!vaultProvider.isOnline() || !vaultProvider.isAuthenticated()) {
                return@withContext Result.failure(IllegalStateException("OFFLINE_OR_UNAUTH"))
            }
            runCatching {
                suspend fun runSyncPass(): SyncOutcome {
                    // Krok A: Zaznamenáme verzi lokálních úprav před stažením ze serveru
                    val (_, _, startVersion) = getLiveState()
                    val remote = vaultProvider.readRemoteData()

                    // Krok B: Po dokončení readRemoteData čteme VŽDY aktuální živý stav (nikdy zastaralý snímek!)
                    val (liveData, liveCloudInitialized, liveVersion) = getLiveState()
                    val localPristine = (!liveCloudInitialized || (liveData.isEmpty() && !liveData.hasDirtyChanges())) &&
                        liveVersion == startVersion

                    if (remote != null && localPristine) {
                        // Nové zařízení / prázdná DB a 0 úprav během stahování: převezmeme cloudovou zálohu 1:1
                        val adopted = NotariumMerger.clearDirty(remote)
                        prefs.markCloudInitialized()
                        prefs.setLastSyncAt(Instant.now().toString())
                        return SyncOutcome(
                            mergedForPush = adopted,
                            remoteData = remote,
                            mergeVersion = startVersion,
                            adoptedRemoteOnly = true
                        )
                    }

                    if (remote == null && localPristine) {
                        // První zařízení bez existující cloudové zálohy -> odemkneme editaci bez prázdného přepisu
                        prefs.markCloudInitialized()
                        prefs.setLastSyncAt(Instant.now().toString())
                        val cleaned = if (!liveData.isEmpty()) {
                            NotariumMerger.clearDirty(liveData).also { vaultProvider.writeRemoteData(it) }
                        } else {
                            liveData
                        }
                        return SyncOutcome(
                            mergedForPush = cleaned,
                            remoteData = null,
                            mergeVersion = liveVersion,
                            adoptedRemoteOnly = false
                        )
                    }

                    // Sloučíme ŽIVÝ lokální stav (včetně všech úprav zapsaných během readRemoteData!) se serverovou verzí
                    val mergedForPush = NotariumMerger.merge(liveData, remote, preserveLocalDirty = false)

                    // Krok C: Odeslání sloučené šifrované zálohy na server
                    vaultProvider.writeRemoteData(mergedForPush)
                    prefs.markCloudInitialized()
                    prefs.setLastSyncAt(Instant.now().toString())

                    return SyncOutcome(
                        mergedForPush = mergedForPush,
                        remoteData = remote,
                        mergeVersion = liveVersion,
                        adoptedRemoteOnly = false
                    )
                }

                try {
                    runSyncPass()
                } catch (_: SyncConflictException) {
                    // Souběžný zápis z jiného zařízení: načteme čerstvou verzi z GitHubu, sloučíme se živým stavem a zkusíme znovu
                    runSyncPass()
                }
            }
        }

    private suspend fun loadFromRoom(theme: NotariumThemeMode): NotariumData {
        val chapters = dao.getAllChapters()
        val pages = dao.getAllPages()
        val todos = dao.getAllTodos().groupBy { it.pageId }
        val tombstones = dao.getAllTombstones().map { DeletedTombstone(it.id, it.deletedAt) }

        fun toPage(e: PageEntity): Page = Page(
            id = e.id,
            title = e.title,
            type = PageType.fromWire(e.type),
            content = e.content,
            todos = (todos[e.id] ?: emptyList()).sortedBy { it.orderIndex }.map { t ->
                TodoItem(
                    id = t.id,
                    text = t.text,
                    done = t.done,
                    order = t.orderIndex,
                    updatedAt = t.updatedAt,
                    dirty = t.dirty
                )
            },
            order = e.orderIndex,
            pinned = e.pinned,
            updatedAt = e.updatedAt,
            dirty = e.dirty
        )

        val chapterPagesMap = pages.filter { it.bucket == PageBucket.CHAPTER }
            .groupBy { it.chapterId }

        fun toChapter(e: ChapterEntity): Chapter = Chapter(
            id = e.id,
            title = e.title,
            order = e.orderIndex,
            archivedAt = if (e.bucket == ChapterBucket.ARCHIVED) e.statusTimestamp else null,
            trashedAt = if (e.bucket == ChapterBucket.TRASHED) e.statusTimestamp else null,
            updatedAt = e.updatedAt,
            dirty = e.dirty,
            pages = NotariumMerger.normalizeChapterPages(
                (chapterPagesMap[e.id] ?: emptyList()).sortedBy { it.orderIndex }.map(::toPage)
            )
        )

        val activeChapters = chapters.filter { it.bucket == ChapterBucket.ACTIVE }.map(::toChapter)
        val archivedChapters = chapters.filter { it.bucket == ChapterBucket.ARCHIVED }.map(::toChapter)
        val trashedChapters = chapters.filter { it.bucket == ChapterBucket.TRASHED }.map(::toChapter)

        val archivedPages = pages.filter { it.bucket == PageBucket.ARCHIVED }.map { e ->
            WrappedPage(
                id = e.wrapperId ?: e.id,
                originalChapterId = e.originalChapterId,
                originalChapterTitle = e.originalChapterTitle ?: "Neznámá",
                archivedAt = e.statusTimestamp,
                updatedAt = e.updatedAt,
                dirty = e.dirty,
                page = toPage(e)
            )
        }

        val trashedPages = pages.filter { it.bucket == PageBucket.TRASHED }.map { e ->
            WrappedPage(
                id = e.wrapperId ?: e.id,
                originalChapterId = e.originalChapterId,
                originalChapterTitle = e.originalChapterTitle ?: "Neznámá",
                trashedAt = e.statusTimestamp,
                updatedAt = e.updatedAt,
                dirty = e.dirty,
                page = toPage(e)
            )
        }

        return NotariumData(
            schemaVersion = 1,
            updatedAt = Instant.now().toString(),
            theme = theme,
            chapters = activeChapters,
            archivedChapters = archivedChapters,
            archivedPages = archivedPages,
            trashedChapters = trashedChapters,
            trashedPages = trashedPages,
            deletedIds = tombstones
        )
    }

    private suspend fun saveToRoom(data: NotariumData) {
        val chapterEntities = mutableListOf<ChapterEntity>()
        val pageEntities = mutableListOf<PageEntity>()
        val todoEntities = mutableListOf<TodoItemEntity>()

        fun addChapterList(list: List<Chapter>, bucket: String) {
            list.forEachIndexed { ci, c ->
                chapterEntities.add(
                    ChapterEntity(
                        id = c.id,
                        title = c.title,
                        orderIndex = ci,
                        bucket = bucket,
                        statusTimestamp = if (bucket == ChapterBucket.ARCHIVED) c.archivedAt else c.trashedAt,
                        updatedAt = c.updatedAt,
                        dirty = c.dirty
                    )
                )
                c.pages.forEachIndexed { pi, p ->
                    pageEntities.add(
                        PageEntity(
                            id = p.id,
                            chapterId = c.id,
                            wrapperId = null,
                            originalChapterId = c.id,
                            originalChapterTitle = c.title,
                            title = p.title,
                            type = p.type.wireValue,
                            content = p.content,
                            orderIndex = pi,
                            pinned = p.pinned,
                            bucket = PageBucket.CHAPTER,
                            statusTimestamp = null,
                            updatedAt = p.updatedAt,
                            dirty = p.dirty
                        )
                    )
                    p.todos.forEachIndexed { ti, t ->
                        todoEntities.add(
                            TodoItemEntity(
                                id = t.id,
                                pageId = p.id,
                                text = t.text,
                                done = t.done,
                                orderIndex = ti,
                                updatedAt = t.updatedAt,
                                dirty = t.dirty
                            )
                        )
                    }
                }
            }
        }

        addChapterList(data.chapters, ChapterBucket.ACTIVE)
        addChapterList(data.archivedChapters, ChapterBucket.ARCHIVED)
        addChapterList(data.trashedChapters, ChapterBucket.TRASHED)

        fun addWrappedPages(list: List<WrappedPage>, bucket: String) {
            list.forEachIndexed { pi, w ->
                val p = w.page
                pageEntities.add(
                    PageEntity(
                        id = p.id,
                        chapterId = null,
                        wrapperId = w.id,
                        originalChapterId = w.originalChapterId,
                        originalChapterTitle = w.originalChapterTitle,
                        title = p.title,
                        type = p.type.wireValue,
                        content = p.content,
                        orderIndex = pi,
                        pinned = p.pinned,
                        bucket = bucket,
                        statusTimestamp = if (bucket == PageBucket.ARCHIVED) w.archivedAt else w.trashedAt,
                        updatedAt = w.updatedAt,
                        dirty = w.dirty || p.dirty
                    )
                )
                p.todos.forEachIndexed { ti, t ->
                    todoEntities.add(
                        TodoItemEntity(
                            id = t.id,
                            pageId = p.id,
                            text = t.text,
                            done = t.done,
                            orderIndex = ti,
                            updatedAt = t.updatedAt,
                            dirty = t.dirty
                        )
                    )
                }
            }
        }

        addWrappedPages(data.archivedPages, PageBucket.ARCHIVED)
        addWrappedPages(data.trashedPages, PageBucket.TRASHED)

        val tombstoneEntities = data.deletedIds.map { DeletedTombstoneEntity(it.id, it.deletedAt) }
        dao.replaceAll(chapterEntities, pageEntities, todoEntities, tombstoneEntities)
    }
}

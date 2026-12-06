package com.notarium.app.data.sync

import com.notarium.app.data.model.Chapter
import com.notarium.app.data.model.DeletedTombstone
import com.notarium.app.data.model.NotariumData
import com.notarium.app.data.model.Page
import com.notarium.app.data.model.TodoItem
import com.notarium.app.data.model.WrappedPage
import com.notarium.app.data.model.parseIsoMillis
import java.time.Instant
import java.util.UUID

/**
 * Bullet-proof slučovací algoritmus (Dirty-Local-Priority + LWW + automatická konfliktní kopie).
 * Zrcadlí algoritmus ve webové verzi notarium-web.html.
 */
object NotariumMerger {

    private enum class ChapLoc { ACTIVE, ARCHIVED, TRASHED }
    private enum class PageLoc { CHAPTER, ARCHIVED, TRASHED }

    private data class LocatedChapter(
        val loc: ChapLoc,
        val order: Int,
        val chapter: Chapter
    )

    private data class LocatedPage(
        val loc: PageLoc,
        val chapterId: String?,
        val order: Int,
        val page: Page,
        val wrapper: WrappedPage?
    )

    private fun pageContentSignature(page: Page): String {
        val todosSig = page.todos.joinToString("\n") { "${if (it.done) "1" else "0"}:${it.text}" }
        return "${page.title}\u0000${page.type.wireValue}\u0000${page.content}\u0000${if (page.pinned) "1" else "0"}\u0000$todosSig"
    }

    private fun isPageDirty(loc: LocatedPage): Boolean =
        loc.page.dirty || loc.wrapper?.dirty == true || loc.page.todos.any { it.dirty }

    fun merge(
        local: NotariumData,
        remote: NotariumData?,
        preserveLocalDirty: Boolean = false
    ): NotariumData {
        if (remote == null) return if (preserveLocalDirty) local else clearDirty(local)

        // Ochrana nového zařízení: prázdná čistá lokální DB nesmí nikdy přepsat cloudová data
        if (local.isEmpty() && !local.hasDirtyChanges()) {
            return clearDirty(remote)
        }

        val tombstones = mutableMapOf<String, DeletedTombstone>()
        (local.deletedIds + remote.deletedIds).forEach { t ->
            val prev = tombstones[t.id]
            if (prev == null || parseIsoMillis(t.deletedAt) > parseIsoMillis(prev.deletedAt)) {
                tombstones[t.id] = t
            }
        }

        fun isDeleted(id: String, updatedAtMs: Long): Boolean {
            val t = tombstones[id] ?: return false
            return parseIsoMillis(t.deletedAt) >= updatedAtMs
        }

        val localPages = collectPages(local)
        val remotePages = collectPages(remote)
        val allPageIds = localPages.keys + remotePages.keys

        val pagesByChapter = mutableMapOf<String, MutableList<Pair<Int, Page>>>()
        val conflictCopiesByChapter = mutableMapOf<String, MutableList<Page>>()
        val archivedPages = mutableListOf<Pair<Int, WrappedPage>>()
        val trashedPages = mutableListOf<Pair<Int, WrappedPage>>()

        for (pid in allPageIds) {
            val lp = localPages[pid]
            val rp = remotePages[pid]
            var winnerFromLocal = false
            var bumpedUpdatedAt: String? = null

            val winner = when {
                lp != null && rp == null -> {
                    winnerFromLocal = true
                    lp
                }
                lp == null && rp != null -> rp
                else -> {
                    val lTime = maxOf(parseIsoMillis(lp!!.page.updatedAt), parseIsoMillis(lp.wrapper?.updatedAt))
                    val rTime = maxOf(parseIsoMillis(rp!!.page.updatedAt), parseIsoMillis(rp.wrapper?.updatedAt))
                    val localDirty = isPageDirty(lp)

                    if (localDirty) {
                        // Bullet-proof ochrana: rozpracované lokální dirty změny NIKDY tiše nepřepíšeme serverem!
                        winnerFromLocal = true
                        if (rTime > lTime) {
                            val nowMs = System.currentTimeMillis()
                            bumpedUpdatedAt = Instant.ofEpochMilli(maxOf(lTime, rTime, nowMs) + 1L).toString()
                            if (pageContentSignature(lp.page) != pageContentSignature(rp.page)) {
                                // Zachováme i novější serverovou verzi jako konfliktní kopii bez ztráty dat
                                val targetChapId = when {
                                    rp.loc == PageLoc.CHAPTER -> rp.chapterId
                                    lp.loc == PageLoc.CHAPTER -> lp.chapterId
                                    else -> null
                                }
                                if (targetChapId != null) {
                                    val baseTitle = rp.page.title.ifBlank { "Bez názvu" }
                                        .replace(Regex("\\s*\\(konflikt ze serveru\\)$"), "")
                                    val conflictTs = Instant.ofEpochMilli(maxOf(lTime, rTime, nowMs) + 2L).toString()
                                    val conflictPage = Page(
                                        id = UUID.randomUUID().toString(),
                                        title = "$baseTitle (konflikt ze serveru)",
                                        type = rp.page.type,
                                        content = rp.page.content,
                                        todos = rp.page.todos.mapIndexed { idx, t ->
                                            TodoItem(
                                                id = UUID.randomUUID().toString(),
                                                text = t.text,
                                                done = t.done,
                                                order = idx,
                                                updatedAt = conflictTs,
                                                dirty = preserveLocalDirty
                                            )
                                        },
                                        order = 9999,
                                        pinned = false,
                                        updatedAt = conflictTs,
                                        dirty = preserveLocalDirty
                                    )
                                    conflictCopiesByChapter.getOrPut(targetChapId) { mutableListOf() }.add(conflictPage)
                                }
                            }
                        }
                        lp
                    } else if (lTime >= rTime) {
                        winnerFromLocal = true
                        lp
                    } else {
                        rp
                    }
                }
            }

            val effUpdatedAt = bumpedUpdatedAt ?: winner.page.updatedAt
            val effTime = maxOf(parseIsoMillis(effUpdatedAt), parseIsoMillis(winner.wrapper?.updatedAt))
            if (isDeleted(pid, effTime)) continue

            val keepDirty = preserveLocalDirty && winnerFromLocal && isPageDirty(winner)
            val cleanPage = winner.page.copy(
                updatedAt = effUpdatedAt,
                dirty = keepDirty,
                todos = winner.page.todos.mapIndexed { idx, t ->
                    t.copy(order = idx, dirty = if (keepDirty) t.dirty else false)
                }
            )

            when (winner.loc) {
                PageLoc.CHAPTER -> {
                    val cid = winner.chapterId ?: continue
                    pagesByChapter.getOrPut(cid) { mutableListOf() }.add(winner.order to cleanPage)
                }
                PageLoc.ARCHIVED -> {
                    val w = winner.wrapper ?: continue
                    archivedPages.add(
                        winner.order to w.copy(
                            updatedAt = bumpedUpdatedAt ?: w.updatedAt,
                            dirty = keepDirty,
                            page = cleanPage
                        )
                    )
                }
                PageLoc.TRASHED -> {
                    val w = winner.wrapper ?: continue
                    trashedPages.add(
                        winner.order to w.copy(
                            updatedAt = bumpedUpdatedAt ?: w.updatedAt,
                            dirty = keepDirty,
                            page = cleanPage
                        )
                    )
                }
            }
        }

        val localChaps = collectChapters(local)
        val remoteChaps = collectChapters(remote)
        val allChapIds = localChaps.keys + remoteChaps.keys

        val activeChaps = mutableListOf<Pair<Int, Chapter>>()
        val archivedChaps = mutableListOf<Pair<Int, Chapter>>()
        val trashedChaps = mutableListOf<Pair<Int, Chapter>>()

        for (cid in allChapIds) {
            val lc = localChaps[cid]
            val rc = remoteChaps[cid]
            var winnerFromLocal = false
            var bumpedChapTs: String? = null

            val winner = when {
                lc != null && rc == null -> {
                    winnerFromLocal = true
                    lc
                }
                lc == null && rc != null -> rc
                else -> {
                    val lTime = parseIsoMillis(lc!!.chapter.updatedAt)
                    val rTime = parseIsoMillis(rc!!.chapter.updatedAt)
                    if (lc.chapter.dirty) {
                        winnerFromLocal = true
                        if (rTime > lTime) {
                            bumpedChapTs = Instant.ofEpochMilli(maxOf(lTime, rTime, System.currentTimeMillis()) + 1L).toString()
                        }
                        lc
                    } else if (lTime >= rTime) {
                        winnerFromLocal = true
                        lc
                    } else {
                        rc
                    }
                }
            }

            val effChapUpdatedAt = bumpedChapTs ?: winner.chapter.updatedAt
            if (isDeleted(cid, parseIsoMillis(effChapUpdatedAt))) continue

            val basePages = (pagesByChapter[cid] ?: emptyList())
                .sortedBy { it.first }
                .map { it.second }
            val conflictPages = (conflictCopiesByChapter[cid] ?: emptyList()).filter { cp ->
                val sig = pageContentSignature(cp)
                basePages.none { bp -> pageContentSignature(bp) == sig }
            }
            val chapPages = normalizeChapterPages(basePages + conflictPages)

            val cleanChap = winner.chapter.copy(
                updatedAt = effChapUpdatedAt,
                dirty = preserveLocalDirty && winnerFromLocal && winner.chapter.dirty,
                pages = chapPages
            )
            when (winner.loc) {
                ChapLoc.ACTIVE -> activeChaps.add(winner.order to cleanChap)
                ChapLoc.ARCHIVED -> archivedChaps.add(winner.order to cleanChap)
                ChapLoc.TRASHED -> trashedChaps.add(winner.order to cleanChap)
            }
        }

        val mergedTheme = when {
            local.themeDirty -> local.theme
            parseIsoMillis(local.updatedAt) >= parseIsoMillis(remote.updatedAt) -> local.theme
            else -> remote.theme
        }

        return NotariumData(
            schemaVersion = 1,
            updatedAt = Instant.now().toString(),
            theme = mergedTheme,
            themeDirty = preserveLocalDirty && local.themeDirty,
            chapters = activeChaps.sortedBy { it.first }.mapIndexed { i, p -> p.second.copy(order = i) },
            archivedChapters = archivedChaps.sortedBy { it.first }.mapIndexed { i, p -> p.second.copy(order = i) },
            archivedPages = archivedPages.sortedBy { it.first }.map { it.second },
            trashedChapters = trashedChaps.sortedBy { it.first }.mapIndexed { i, p -> p.second.copy(order = i) },
            trashedPages = trashedPages.sortedBy { it.first }.map { it.second },
            deletedIds = tombstones.values.toList()
        )
    }

    fun normalizeChapterPages(pages: List<Page>): List<Page> {
        if (pages.isEmpty()) return emptyList()
        val pinnedWinnerId = pages
            .filter { it.pinned }
            .maxByOrNull { parseIsoMillis(it.updatedAt) }
            ?.id

        val normalized = pages.map { p ->
            val shouldBePinned = p.id == pinnedWinnerId
            if (p.pinned != shouldBePinned) p.copy(pinned = shouldBePinned) else p
        }
        val pinned = normalized.filter { it.pinned }
        val unpinned = normalized.filterNot { it.pinned }
        return (pinned + unpinned).mapIndexed { idx, p -> p.copy(order = idx) }
    }

    fun clearDirty(data: NotariumData): NotariumData {
        fun cleanChap(c: Chapter) = c.copy(
            dirty = false,
            pages = normalizeChapterPages(c.pages).mapIndexed { pi, p ->
                p.copy(
                    order = pi,
                    dirty = false,
                    todos = p.todos.mapIndexed { ti, t -> t.copy(order = ti, dirty = false) }
                )
            }
        )
        return data.copy(
            themeDirty = false,
            chapters = data.chapters.mapIndexed { i, c -> cleanChap(c).copy(order = i) },
            archivedChapters = data.archivedChapters.mapIndexed { i, c -> cleanChap(c).copy(order = i) },
            trashedChapters = data.trashedChapters.mapIndexed { i, c -> cleanChap(c).copy(order = i) },
            archivedPages = data.archivedPages.map { w -> w.copy(dirty = false, page = w.page.copy(dirty = false)) },
            trashedPages = data.trashedPages.map { w -> w.copy(dirty = false, page = w.page.copy(dirty = false)) }
        )
    }

    private fun collectChapters(data: NotariumData): Map<String, LocatedChapter> {
        val map = mutableMapOf<String, LocatedChapter>()
        data.chapters.forEachIndexed { i, c -> map[c.id] = LocatedChapter(ChapLoc.ACTIVE, i, c) }
        data.archivedChapters.forEachIndexed { i, c -> map[c.id] = LocatedChapter(ChapLoc.ARCHIVED, i, c) }
        data.trashedChapters.forEachIndexed { i, c -> map[c.id] = LocatedChapter(ChapLoc.TRASHED, i, c) }
        return map
    }

    private fun collectPages(data: NotariumData): Map<String, LocatedPage> {
        val map = mutableMapOf<String, LocatedPage>()
        fun put(loc: LocatedPage) {
            val prev = map[loc.page.id]
            if (prev == null || parseIsoMillis(loc.page.updatedAt) >= parseIsoMillis(prev.page.updatedAt)) {
                map[loc.page.id] = loc
            }
        }
        (data.chapters + data.archivedChapters + data.trashedChapters).forEach { c ->
            c.pages.forEachIndexed { i, p ->
                put(LocatedPage(PageLoc.CHAPTER, c.id, i, p, null))
            }
        }
        data.archivedPages.forEachIndexed { i, w ->
            put(LocatedPage(PageLoc.ARCHIVED, null, i, w.page, w))
        }
        data.trashedPages.forEachIndexed { i, w ->
            put(LocatedPage(PageLoc.TRASHED, null, i, w.page, w))
        }
        return map
    }
}

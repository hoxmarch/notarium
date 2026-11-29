package com.notarium.app.data.sync

import com.notarium.app.data.model.Chapter
import com.notarium.app.data.model.DeletedTombstone
import com.notarium.app.data.model.NotariumData
import com.notarium.app.data.model.Page
import com.notarium.app.data.model.WrappedPage
import com.notarium.app.data.model.parseIsoMillis
import java.time.Instant

/**
 * Slučovací algoritmus Last-Write-Wins podle ISO timestampu updatedAt se zachováním pořadí.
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

    fun merge(local: NotariumData, remote: NotariumData?): NotariumData {
        if (remote == null) return clearDirty(local)

        // Ochrana nového zařízení: prázdná čistá lokální DB nesmí nikdy přepsat cloudová data ani při novějším timestampu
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
        val archivedPages = mutableListOf<Pair<Int, WrappedPage>>()
        val trashedPages = mutableListOf<Pair<Int, WrappedPage>>()

        for (pid in allPageIds) {
            val lp = localPages[pid]
            val rp = remotePages[pid]
            val winner = when {
                lp != null && rp == null -> lp
                lp == null && rp != null -> rp
                else -> {
                    val lTime = maxOf(parseIsoMillis(lp!!.page.updatedAt), parseIsoMillis(lp.wrapper?.updatedAt))
                    val rTime = maxOf(parseIsoMillis(rp!!.page.updatedAt), parseIsoMillis(rp.wrapper?.updatedAt))
                    if (lTime >= rTime) lp else rp
                }
            }

            val effTime = maxOf(parseIsoMillis(winner.page.updatedAt), parseIsoMillis(winner.wrapper?.updatedAt))
            if (isDeleted(pid, effTime)) continue

            val cleanPage = winner.page.copy(
                dirty = false,
                todos = winner.page.todos.mapIndexed { idx, t -> t.copy(order = idx, dirty = false) }
            )

            when (winner.loc) {
                PageLoc.CHAPTER -> {
                    val cid = winner.chapterId ?: continue
                    pagesByChapter.getOrPut(cid) { mutableListOf() }.add(winner.order to cleanPage)
                }
                PageLoc.ARCHIVED -> {
                    val w = winner.wrapper ?: continue
                    archivedPages.add(winner.order to w.copy(dirty = false, page = cleanPage))
                }
                PageLoc.TRASHED -> {
                    val w = winner.wrapper ?: continue
                    trashedPages.add(winner.order to w.copy(dirty = false, page = cleanPage))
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
            val winner = when {
                lc != null && rc == null -> lc
                lc == null && rc != null -> rc
                else -> {
                    val lTime = parseIsoMillis(lc!!.chapter.updatedAt)
                    val rTime = parseIsoMillis(rc!!.chapter.updatedAt)
                    if (lTime >= rTime) lc else rc
                }
            }

            if (isDeleted(cid, parseIsoMillis(winner.chapter.updatedAt))) continue

            val rawPages = (pagesByChapter[cid] ?: emptyList())
                .sortedBy { it.first }
                .map { it.second }
            val chapPages = normalizeChapterPages(rawPages)

            val cleanChap = winner.chapter.copy(dirty = false, pages = chapPages)
            when (winner.loc) {
                ChapLoc.ACTIVE -> activeChaps.add(winner.order to cleanChap)
                ChapLoc.ARCHIVED -> archivedChaps.add(winner.order to cleanChap)
                ChapLoc.TRASHED -> trashedChaps.add(winner.order to cleanChap)
            }
        }

        val mergedTheme = if (parseIsoMillis(local.updatedAt) >= parseIsoMillis(remote.updatedAt)) {
            local.theme
        } else {
            remote.theme
        }

        return NotariumData(
            schemaVersion = 1,
            updatedAt = Instant.now().toString(),
            theme = mergedTheme,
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

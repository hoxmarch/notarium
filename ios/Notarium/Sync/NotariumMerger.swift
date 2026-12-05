import Foundation

/// Slučovací algoritmus Last-Write-Wins podle ISO timestampu updatedAt se zachováním pořadí a Pin-up pravidla.
/// Zrcadlí NotariumMerger.kt (Android) a mergeNotariumData() (Web).
public enum NotariumMerger {
    private enum ChapLoc { case active, archived, trashed }
    private enum PageLoc { case chapter, archived, trashed }

    private struct LocatedChapter {
        let loc: ChapLoc
        let order: Int
        let chapter: Chapter
    }

    private struct LocatedPage {
        let loc: PageLoc
        let chapterId: String?
        let order: Int
        let page: Page
        let wrapper: WrappedPage?
    }

    public static func normalizeChapterPages(_ pages: [Page]) -> [Page] {
        guard !pages.isEmpty else { return [] }
        let pinnedWinnerId = pages
            .filter { $0.pinned }
            .max { NotariumDate.parseMillis($0.updatedAt) < NotariumDate.parseMillis($1.updatedAt) }?
            .id

        let normalized = pages.map { p -> Page in
            var copy = p
            copy.pinned = (pinnedWinnerId != nil && p.id == pinnedWinnerId)
            return copy
        }
        let ordered = normalized.filter { $0.pinned } + normalized.filter { !$0.pinned }
        return ordered.enumerated().map { idx, p in
            var copy = p
            copy.order = idx
            return copy
        }
    }

    public static func clearDirty(_ data: NotariumData) -> NotariumData {
        func cleanChap(_ c: Chapter, order: Int) -> Chapter {
            var copy = c
            copy.order = order
            copy.dirty = false
            copy.pages = normalizeChapterPages(c.pages).enumerated().map { pi, p in
                var pCopy = p
                pCopy.order = pi
                pCopy.dirty = false
                pCopy.todos = p.todos.enumerated().map { ti, t in
                    var tCopy = t
                    tCopy.order = ti
                    tCopy.dirty = false
                    return tCopy
                }
                return pCopy
            }
            return copy
        }

        var out = data
        out.chapters = data.chapters.enumerated().map { cleanChap($1, order: $0) }
        out.archivedChapters = data.archivedChapters.enumerated().map { cleanChap($1, order: $0) }
        out.trashedChapters = data.trashedChapters.enumerated().map { cleanChap($1, order: $0) }
        out.archivedPages = data.archivedPages.map { w in
            var wc = w
            wc.dirty = false
            wc.page.dirty = false
            return wc
        }
        out.trashedPages = data.trashedPages.map { w in
            var wc = w
            wc.dirty = false
            wc.page.dirty = false
            return wc
        }
        return out
    }

    public static func merge(local: NotariumData, remote: NotariumData?) -> NotariumData {
        guard let remote else { return clearDirty(local) }

        // Ochrana nového zařízení: prázdná čistá lokální DB nesmí nikdy přepsat cloudová data ani při novějším timestampu
        if local.isEmpty && !local.hasDirtyChanges {
            return clearDirty(remote)
        }

        var tombstones: [String: DeletedTombstone] = [:]
        for t in (local.deletedIds + remote.deletedIds) {
            if let prev = tombstones[t.id] {
                if NotariumDate.parseMillis(t.deletedAt) > NotariumDate.parseMillis(prev.deletedAt) {
                    tombstones[t.id] = t
                }
            } else {
                tombstones[t.id] = t
            }
        }

        func isDeleted(_ id: String, updatedAtMs: Int64) -> Bool {
            guard let t = tombstones[id] else { return false }
            return NotariumDate.parseMillis(t.deletedAt) >= updatedAtMs
        }

        let localPages = collectPages(local)
        let remotePages = collectPages(remote)
        let allPageIds = Set(localPages.keys).union(remotePages.keys)

        var pagesByChapter: [String: [(Int, Page)]] = [:]
        var archivedPages: [(Int, WrappedPage)] = []
        var trashedPages: [(Int, WrappedPage)] = []

        for pid in allPageIds {
            let lp = localPages[pid]
            let rp = remotePages[pid]
            let winner: LocatedPage
            if let lp, rp == nil {
                winner = lp
            } else if lp == nil, let rp {
                winner = rp
            } else if let lp, let rp {
                let lTime = max(NotariumDate.parseMillis(lp.page.updatedAt), NotariumDate.parseMillis(lp.wrapper?.updatedAt))
                let rTime = max(NotariumDate.parseMillis(rp.page.updatedAt), NotariumDate.parseMillis(rp.wrapper?.updatedAt))
                winner = lTime >= rTime ? lp : rp
            } else {
                continue
            }

            let effTime = max(NotariumDate.parseMillis(winner.page.updatedAt), NotariumDate.parseMillis(winner.wrapper?.updatedAt))
            if isDeleted(pid, updatedAtMs: effTime) { continue }

            var cleanPage = winner.page
            cleanPage.dirty = false
            cleanPage.todos = winner.page.todos.enumerated().map { idx, t in
                var tc = t
                tc.order = idx
                tc.dirty = false
                return tc
            }

            switch winner.loc {
            case .chapter:
                guard let cid = winner.chapterId else { continue }
                pagesByChapter[cid, default: []].append((winner.order, cleanPage))
            case .archived:
                guard var w = winner.wrapper else { continue }
                w.dirty = false
                w.page = cleanPage
                archivedPages.append((winner.order, w))
            case .trashed:
                guard var w = winner.wrapper else { continue }
                w.dirty = false
                w.page = cleanPage
                trashedPages.append((winner.order, w))
            }
        }

        let localChaps = collectChapters(local)
        let remoteChaps = collectChapters(remote)
        let allChapIds = Set(localChaps.keys).union(remoteChaps.keys)

        var activeChaps: [(Int, Chapter)] = []
        var archivedChaps: [(Int, Chapter)] = []
        var trashedChaps: [(Int, Chapter)] = []

        for cid in allChapIds {
            let lc = localChaps[cid]
            let rc = remoteChaps[cid]
            let winner: LocatedChapter
            if let lc, rc == nil {
                winner = lc
            } else if lc == nil, let rc {
                winner = rc
            } else if let lc, let rc {
                let lTime = NotariumDate.parseMillis(lc.chapter.updatedAt)
                let rTime = NotariumDate.parseMillis(rc.chapter.updatedAt)
                winner = lTime >= rTime ? lc : rc
            } else {
                continue
            }

            if isDeleted(cid, updatedAtMs: NotariumDate.parseMillis(winner.chapter.updatedAt)) { continue }

            let rawPages = (pagesByChapter[cid] ?? []).sorted { $0.0 < $1.0 }.map { $0.1 }
            var cleanChap = winner.chapter
            cleanChap.dirty = false
            cleanChap.pages = normalizeChapterPages(rawPages)

            switch winner.loc {
            case .active: activeChaps.append((winner.order, cleanChap))
            case .archived: archivedChaps.append((winner.order, cleanChap))
            case .trashed: trashedChaps.append((winner.order, cleanChap))
            }
        }

        let mergedTheme = NotariumDate.parseMillis(local.updatedAt) >= NotariumDate.parseMillis(remote.updatedAt)
            ? local.theme
            : remote.theme

        func finalize(_ items: [(Int, Chapter)]) -> [Chapter] {
            items.sorted { $0.0 < $1.0 }.enumerated().map { idx, pair in
                var c = pair.1
                c.order = idx
                return c
            }
        }

        return NotariumData(
            schemaVersion: 1,
            updatedAt: NotariumDate.nowISO(),
            theme: mergedTheme,
            chapters: finalize(activeChaps),
            archivedChapters: finalize(archivedChaps),
            archivedPages: archivedPages.sorted { $0.0 < $1.0 }.map { $0.1 },
            trashedChapters: finalize(trashedChaps),
            trashedPages: trashedPages.sorted { $0.0 < $1.0 }.map { $0.1 },
            deletedIds: Array(tombstones.values)
        )
    }

    private static func collectChapters(_ data: NotariumData) -> [String: LocatedChapter] {
        var map: [String: LocatedChapter] = [:]
        for (i, c) in data.chapters.enumerated() { map[c.id] = LocatedChapter(loc: .active, order: i, chapter: c) }
        for (i, c) in data.archivedChapters.enumerated() { map[c.id] = LocatedChapter(loc: .archived, order: i, chapter: c) }
        for (i, c) in data.trashedChapters.enumerated() { map[c.id] = LocatedChapter(loc: .trashed, order: i, chapter: c) }
        return map
    }

    private static func collectPages(_ data: NotariumData) -> [String: LocatedPage] {
        var map: [String: LocatedPage] = [:]
        func put(_ loc: LocatedPage) {
            if let prev = map[loc.page.id] {
                if NotariumDate.parseMillis(loc.page.updatedAt) >= NotariumDate.parseMillis(prev.page.updatedAt) {
                    map[loc.page.id] = loc
                }
            } else {
                map[loc.page.id] = loc
            }
        }
        for c in (data.chapters + data.archivedChapters + data.trashedChapters) {
            for (i, p) in c.pages.enumerated() {
                put(LocatedPage(loc: .chapter, chapterId: c.id, order: i, page: p, wrapper: nil))
            }
        }
        for (i, w) in data.archivedPages.enumerated() {
            put(LocatedPage(loc: .archived, chapterId: nil, order: i, page: w.page, wrapper: w))
        }
        for (i, w) in data.trashedPages.enumerated() {
            put(LocatedPage(loc: .trashed, chapterId: nil, order: i, page: w.page, wrapper: w))
        }
        return map
    }
}

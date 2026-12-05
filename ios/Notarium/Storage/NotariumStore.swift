import Foundation
import Security
import SwiftUI

private enum KeychainHelper {
    static let service = "com.notarium.app.vault"

    static func save(_ value: String, account: String) {
        let data = Data(value.utf8)
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(query as CFDictionary)
        var addQuery = query
        addQuery[kSecValueData as String] = data
        addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
        SecItemAdd(addQuery as CFDictionary, nil)
    }

    static func load(account: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        guard status == errSecSuccess, let data = item as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func delete(account: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(query as CFDictionary)
    }
}

@MainActor
public final class NotariumStore: ObservableObject {
    @Published public var data: NotariumData = NotariumData()
    @Published public var uiScale: Double = 1.0
    @Published public var syncStatus: SyncStatus = .offline
    @Published public var vaultConnected: Bool = false
    @Published public var vaultRepo: String = VaultConfig.defaultRepo
    @Published public var vaultToken: String = ""
    @Published public var vaultPassphrase: String = ""
    @Published public var cloudInitialized: Bool = false
    @Published public var syncMessage: String? = nil
    @Published public var toastMessage: String? = nil

    private let provider = GitHubVaultProvider()
    private let defaults = UserDefaults.standard
    private var debounceTask: Task<Void, Never>?

    private enum PrefKeys {
        static let uiScale = "notarium_ui_scale"
        static let vaultRepo = "notarium_vault_repo"
        static let cloudInitialized = "notarium_cloud_initialized"
        static let lastSyncAt = "notarium_last_sync_at"
    }

    public var palette: NotariumPalette {
        NotariumPalette.forMode(data.theme)
    }

    public var isEditingLocked: Bool {
        !cloudInitialized && data.isEmpty
    }

    public var archiveCount: Int {
        data.archivedChapters.count + data.archivedPages.count
    }

    public var trashCount: Int {
        data.trashedChapters.count + data.trashedPages.count
    }

    public var credentials: VaultCredentials {
        VaultCredentials(repo: vaultRepo, token: vaultToken, passphrase: vaultPassphrase)
    }

    public init() {
        if ProcessInfo.processInfo.arguments.contains("--uitest-reset") {
            resetForUITests()
        }
        loadFromDisk()
        if credentials.isReady {
            Task { await syncNow() }
        }
    }

    private func resetForUITests() {
        try? FileManager.default.removeItem(at: dbFileURL)
        defaults.removeObject(forKey: PrefKeys.uiScale)
        defaults.removeObject(forKey: PrefKeys.vaultRepo)
        defaults.removeObject(forKey: PrefKeys.cloudInitialized)
        defaults.removeObject(forKey: PrefKeys.lastSyncAt)
        KeychainHelper.delete(account: "vault_token")
        KeychainHelper.delete(account: "vault_passphrase")
    }

    // MARK: - Persistence

    private var dbFileURL: URL {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        let appDir = dir.appendingPathComponent("Notarium", isDirectory: true)
        try? FileManager.default.createDirectory(at: appDir, withIntermediateDirectories: true)
        return appDir.appendingPathComponent("notarium-db.json")
    }

    private func loadFromDisk() {
        let savedScale = defaults.double(forKey: PrefKeys.uiScale)
        uiScale = savedScale > 0 ? min(max(savedScale, 0.85), 1.40) : 1.0

        let savedRepo = defaults.string(forKey: PrefKeys.vaultRepo) ?? VaultConfig.defaultRepo
        vaultRepo = savedRepo.isEmpty ? VaultConfig.defaultRepo : savedRepo
        vaultToken = KeychainHelper.load(account: "vault_token") ?? ""
        vaultPassphrase = KeychainHelper.load(account: "vault_passphrase") ?? ""
        vaultConnected = credentials.isReady
        cloudInitialized = defaults.bool(forKey: PrefKeys.cloudInitialized)

        if let raw = try? String(contentsOf: dbFileURL, encoding: .utf8),
           let decoded = try? NotariumJSONCodec.decode(raw) {
            var normalized = decoded
            normalized.chapters = decoded.chapters.map { c in
                var copy = c
                copy.pages = NotariumMerger.normalizeChapterPages(c.pages)
                return copy
            }
            data = normalized
            if !data.isEmpty && !cloudInitialized {
                cloudInitialized = true
                defaults.set(true, forKey: PrefKeys.cloudInitialized)
            }
        } else {
            data = NotariumData(schemaVersion: 1, updatedAt: epochZeroISO, theme: .default)
        }

        if !credentials.isReady {
            syncStatus = .offline
            syncMessage = "Nepřipojeno k trezoru – připojte GitHub trezor pro stažení zálohy."
        }
    }

    private func saveToDisk() {
        guard let encoded = try? NotariumJSONCodec.encode(data) else { return }
        try? encoded.write(to: dbFileURL, atomically: true, encoding: .utf8)
    }

    private func mutate(_ transform: (inout NotariumData) -> Void) {
        var next = data
        transform(&next)
        next.updatedAt = NotariumDate.nowISO()
        data = next
        saveToDisk()
        scheduleSync()
    }

    public func showToast(_ msg: String) {
        toastMessage = msg
        Task {
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            if toastMessage == msg { toastMessage = nil }
        }
    }

    // MARK: - Sync & Vault

    public func unlockWithoutCloud() {
        cloudInitialized = true
        defaults.set(true, forKey: PrefKeys.cloudInitialized)
    }

    public func connectVault(repoRaw: String, tokenRaw: String, passphraseRaw: String, rollbackOnFailure: Bool) {
        let cleanRepo = VaultConfig.normalizeRepo(repoRaw)
        let cleanToken = tokenRaw.trimmingCharacters(in: .whitespacesAndNewlines)

        guard VaultConfig.isValidRepo(cleanRepo) else {
            syncStatus = .offline
            syncMessage = "Zadejte platný repozitář (např. hoxmarch/vault-notarium)."
            return
        }
        guard !cleanToken.isEmpty else {
            syncStatus = .offline
            syncMessage = "Zadejte GitHub Personal Access Token."
            return
        }
        guard !passphraseRaw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            syncStatus = .offline
            syncMessage = "Zadejte šifrovací heslo (E2EE passphrase)."
            return
        }

        vaultRepo = cleanRepo
        vaultToken = cleanToken
        vaultPassphrase = passphraseRaw
        vaultConnected = true
        defaults.set(cleanRepo, forKey: PrefKeys.vaultRepo)
        KeychainHelper.save(cleanToken, account: "vault_token")
        KeychainHelper.save(passphraseRaw, account: "vault_passphrase")

        Task {
            await provider.clearCachedSha()
            await syncNow(rollbackOnFailure: rollbackOnFailure)
        }
    }

    public func disconnectVault() {
        vaultToken = ""
        vaultPassphrase = ""
        vaultConnected = false
        syncStatus = .offline
        syncMessage = "Odpojeno od GitHub trezoru."
        KeychainHelper.delete(account: "vault_token")
        KeychainHelper.delete(account: "vault_passphrase")
        Task { await provider.clearCachedSha() }
    }

    private func scheduleSync() {
        guard credentials.isReady else {
            syncStatus = .offline
            syncMessage = "GitHub trezor není připojen – změny jsou uloženy lokálně."
            return
        }
        debounceTask?.cancel()
        debounceTask = Task {
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            guard !Task.isCancelled else { return }
            await syncNow()
        }
    }

    public func syncNow(rollbackOnFailure: Bool = false) async {
        let creds = credentials
        guard creds.isReady else {
            syncStatus = .offline
            syncMessage = "Připojte šifrovaný GitHub trezor."
            return
        }

        syncStatus = .syncing
        syncMessage = "Stahuji, dešifruji a synchronizuji s GitHub trezorem..."

        do {
            func runSyncPass() async throws -> NotariumData {
                let localPristine = !cloudInitialized || (data.isEmpty && !data.hasDirtyChanges)
                let remote = try await provider.readRemote(credentials: creds)

                if let remote, localPristine {
                    let adopted = NotariumMerger.clearDirty(remote)
                    return adopted
                }

                if remote == nil && localPristine {
                    if !data.isEmpty {
                        let cleaned = NotariumMerger.clearDirty(data)
                        try await provider.writeRemote(cleaned, credentials: creds)
                        return cleaned
                    }
                    return data
                }

                let merged = NotariumMerger.merge(local: data, remote: remote)
                try await provider.writeRemote(merged, credentials: creds)
                return merged
            }

            let finalData: NotariumData
            do {
                finalData = try await runSyncPass()
            } catch VaultSyncError.conflict {
                finalData = try await runSyncPass()
            }

            data = finalData
            cloudInitialized = true
            vaultConnected = true
            defaults.set(true, forKey: PrefKeys.cloudInitialized)
            defaults.set(NotariumDate.nowISO(), forKey: PrefKeys.lastSyncAt)
            saveToDisk()

            syncStatus = .synced
            syncMessage = "Zašifrováno a uloženo v trezoru (\(creds.repo))"
        } catch {
            if rollbackOnFailure {
                disconnectVault()
            }
            syncStatus = .offline
            syncMessage = "Chyba synchronizace: \(error.localizedDescription)"
        }
    }

    // MARK: - Chapters

    @discardableResult
    public func createChapter(title: String) -> Chapter? {
        guard !isEditingLocked else { return nil }
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let ts = NotariumDate.nowISO()
        let newChap = Chapter(title: trimmed, pages: [], order: data.chapters.count, updatedAt: ts, dirty: true)
        mutate { d in
            d.chapters.append(newChap)
        }
        return newChap
    }

    public func renameChapter(id: String, newTitle: String) {
        let trimmed = newTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let i = d.chapters.firstIndex(where: { $0.id == id }) else { return }
            d.chapters[i].title = trimmed
            d.chapters[i].updatedAt = ts
            d.chapters[i].dirty = true
        }
    }

    public func moveChapter(id: String, delta: Int) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.chapters.firstIndex(where: { $0.id == id }) else { return }
            let target = idx + delta
            guard d.chapters.indices.contains(target) else { return }
            let item = d.chapters.remove(at: idx)
            d.chapters.insert(item, at: target)
            for i in d.chapters.indices {
                d.chapters[i].order = i
                d.chapters[i].updatedAt = ts
                d.chapters[i].dirty = true
            }
        }
    }

    public func archiveChapter(id: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.chapters.firstIndex(where: { $0.id == id }) else { return }
            var chap = d.chapters.remove(at: idx)
            chap.archivedAt = ts
            chap.updatedAt = ts
            chap.dirty = true
            d.archivedChapters.insert(chap, at: 0)
        }
    }

    public func trashChapter(id: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.chapters.firstIndex(where: { $0.id == id }) else { return }
            var chap = d.chapters.remove(at: idx)
            chap.trashedAt = ts
            chap.updatedAt = ts
            chap.dirty = true
            d.trashedChapters.insert(chap, at: 0)
        }
    }

    // MARK: - Pages

    private func insertPageRespectingPin(_ existing: [Page], newPage: Page) -> [Page] {
        let pinned = existing.filter { $0.pinned }
        let unpinned = existing.filter { !$0.pinned }
        var combined: [Page]
        if newPage.pinned && pinned.isEmpty {
            combined = [newPage] + unpinned
        } else {
            var sanitized = newPage
            if !pinned.isEmpty { sanitized.pinned = false }
            combined = pinned + [sanitized] + unpinned
        }
        return combined.enumerated().map { i, p in
            var copy = p
            copy.order = i
            return copy
        }
    }

    @discardableResult
    public func createPage(in chapterId: String) -> Page? {
        guard !isEditingLocked else { return nil }
        let ts = NotariumDate.nowISO()
        let newPage = Page(title: "Nová poznámka", type: .text, content: "", todos: [], order: 0, pinned: false, updatedAt: ts, dirty: true)
        var created = false
        mutate { d in
            guard let i = d.chapters.firstIndex(where: { $0.id == chapterId }) else { return }
            d.chapters[i].pages = insertPageRespectingPin(d.chapters[i].pages, newPage: newPage)
            d.chapters[i].updatedAt = ts
            d.chapters[i].dirty = true
            created = true
        }
        return created ? newPage : nil
    }

    public func togglePinPage(chapterId: String, pageId: String) {
        let ts = NotariumDate.nowISO()
        var nowPinned = false
        mutate { d in
            guard let ci = d.chapters.firstIndex(where: { $0.id == chapterId }),
                  let target = d.chapters[ci].pages.first(where: { $0.id == pageId }) else { return }
            nowPinned = !target.pinned
            for pi in d.chapters[ci].pages.indices {
                if d.chapters[ci].pages[pi].id == pageId {
                    d.chapters[ci].pages[pi].pinned = nowPinned
                    d.chapters[ci].pages[pi].updatedAt = ts
                    d.chapters[ci].pages[pi].dirty = true
                } else if nowPinned && d.chapters[ci].pages[pi].pinned {
                    d.chapters[ci].pages[pi].pinned = false
                    d.chapters[ci].pages[pi].updatedAt = ts
                    d.chapters[ci].pages[pi].dirty = true
                }
            }
            d.chapters[ci].pages = NotariumMerger.normalizeChapterPages(d.chapters[ci].pages)
            d.chapters[ci].updatedAt = ts
            d.chapters[ci].dirty = true
        }
        showToast(nowPinned ? "Poznámka připnuta na první pozici." : "Poznámka odepnuta.")
    }

    public func movePage(chapterId: String, pageId: String, delta: Int) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let ci = d.chapters.firstIndex(where: { $0.id == chapterId }),
                  let idx = d.chapters[ci].pages.firstIndex(where: { $0.id == pageId }) else { return }
            let target = idx + delta
            let hasPinnedFirst = d.chapters[ci].pages.first?.pinned == true
            guard d.chapters[ci].pages.indices.contains(target),
                  !d.chapters[ci].pages[idx].pinned,
                  !(hasPinnedFirst && target == 0) else { return }
            let moved = d.chapters[ci].pages.remove(at: idx)
            d.chapters[ci].pages.insert(moved, at: target)
            for i in d.chapters[ci].pages.indices {
                d.chapters[ci].pages[i].order = i
                d.chapters[ci].pages[i].updatedAt = ts
                d.chapters[ci].pages[i].dirty = true
            }
            d.chapters[ci].updatedAt = ts
            d.chapters[ci].dirty = true
        }
    }

    public func copyPage(sourceChapterId: String, pageId: String, targetChapterId: String) {
        guard let srcChap = data.chapters.first(where: { $0.id == sourceChapterId }),
              let srcPage = srcChap.pages.first(where: { $0.id == pageId }) else { return }
        let ts = NotariumDate.nowISO()
        let cloned = Page(
            title: "\(srcPage.title.isEmpty ? "Bez názvu" : srcPage.title) (kopie)",
            type: srcPage.type,
            content: srcPage.content,
            todos: srcPage.todos.enumerated().map { i, t in
                TodoItem(text: t.text, done: t.done, order: i, updatedAt: ts, dirty: true)
            },
            order: 0,
            pinned: false,
            updatedAt: ts,
            dirty: true
        )
        mutate { d in
            guard let ti = d.chapters.firstIndex(where: { $0.id == targetChapterId }) else { return }
            d.chapters[ti].pages = insertPageRespectingPin(d.chapters[ti].pages, newPage: cloned)
            d.chapters[ti].updatedAt = ts
            d.chapters[ti].dirty = true
        }
        showToast("Stránka byla zkopírována.")
    }

    public func updatePage(chapterId: String, pageId: String, _ transform: (inout Page, String) -> Void) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let ci = d.chapters.firstIndex(where: { $0.id == chapterId }),
                  let pi = d.chapters[ci].pages.firstIndex(where: { $0.id == pageId }) else { return }
            transform(&d.chapters[ci].pages[pi], ts)
            d.chapters[ci].pages[pi].updatedAt = ts
            d.chapters[ci].pages[pi].dirty = true
            d.chapters[ci].updatedAt = ts
            d.chapters[ci].dirty = true
        }
    }

    public func setPageType(chapterId: String, pageId: String, type: PageType) {
        updatePage(chapterId: chapterId, pageId: pageId) { page, ts in
            guard page.type != type else { return }
            if type == .text {
                if page.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !page.todos.isEmpty {
                    page.content = page.todos.map { ($0.done ? "✓ " : "• ") + $0.text }.joined(separator: "\n")
                }
                page.type = .text
            } else {
                if page.todos.isEmpty && !page.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    let lines = page.content.components(separatedBy: .newlines)
                        .map { $0.trimmingCharacters(in: .whitespaces) }
                        .filter { !$0.isEmpty }
                    page.todos = lines.enumerated().map { i, line in
                        let cleaned = line.replacingOccurrences(of: "^[•\\-*✓]\\s*", with: "", options: .regularExpression)
                        return TodoItem(text: cleaned, done: line.hasPrefix("✓"), order: i, updatedAt: ts, dirty: true)
                    }
                }
                page.type = .todo
            }
        }
    }

    public func addTodo(chapterId: String, pageId: String, text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        updatePage(chapterId: chapterId, pageId: pageId) { page, ts in
            let item = TodoItem(text: trimmed, done: false, order: page.todos.count, updatedAt: ts, dirty: true)
            page.todos.append(item)
        }
    }

    public func toggleTodo(chapterId: String, pageId: String, todoId: String) {
        updatePage(chapterId: chapterId, pageId: pageId) { page, ts in
            guard let i = page.todos.firstIndex(where: { $0.id == todoId }) else { return }
            page.todos[i].done.toggle()
            page.todos[i].updatedAt = ts
            page.todos[i].dirty = true
        }
    }

    public func updateTodoText(chapterId: String, pageId: String, todoId: String, text: String) {
        updatePage(chapterId: chapterId, pageId: pageId) { page, ts in
            guard let i = page.todos.firstIndex(where: { $0.id == todoId }) else { return }
            page.todos[i].text = text
            page.todos[i].updatedAt = ts
            page.todos[i].dirty = true
        }
    }

    public func deleteTodo(chapterId: String, pageId: String, todoId: String) {
        updatePage(chapterId: chapterId, pageId: pageId) { page, _ in
            page.todos.removeAll { $0.id == todoId }
            for i in page.todos.indices { page.todos[i].order = i }
        }
    }

    public func archivePage(chapterId: String, pageId: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let ci = d.chapters.firstIndex(where: { $0.id == chapterId }),
                  let pi = d.chapters[ci].pages.firstIndex(where: { $0.id == pageId }) else { return }
            var page = d.chapters[ci].pages.remove(at: pi)
            page.updatedAt = ts
            page.dirty = true
            let chap = d.chapters[ci]
            d.chapters[ci].updatedAt = ts
            d.chapters[ci].dirty = true
            let wrapped = WrappedPage(
                originalChapterId: chap.id,
                originalChapterTitle: chap.title,
                archivedAt: ts,
                updatedAt: ts,
                dirty: true,
                page: page
            )
            d.archivedPages.insert(wrapped, at: 0)
        }
    }

    public func trashPage(chapterId: String, pageId: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let ci = d.chapters.firstIndex(where: { $0.id == chapterId }),
                  let pi = d.chapters[ci].pages.firstIndex(where: { $0.id == pageId }) else { return }
            var page = d.chapters[ci].pages.remove(at: pi)
            page.updatedAt = ts
            page.dirty = true
            let chap = d.chapters[ci]
            d.chapters[ci].updatedAt = ts
            d.chapters[ci].dirty = true
            let wrapped = WrappedPage(
                originalChapterId: chap.id,
                originalChapterTitle: chap.title,
                trashedAt: ts,
                updatedAt: ts,
                dirty: true,
                page: page
            )
            d.trashedPages.insert(wrapped, at: 0)
        }
    }

    // MARK: - Archive & Trash

    public func restoreArchivedChapter(id: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.archivedChapters.firstIndex(where: { $0.id == id }) else { return }
            var c = d.archivedChapters.remove(at: idx)
            c.archivedAt = nil
            c.order = d.chapters.count
            c.updatedAt = ts
            c.dirty = true
            d.chapters.append(c)
        }
    }

    public func moveArchivedChapterToTrash(id: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.archivedChapters.firstIndex(where: { $0.id == id }) else { return }
            var c = d.archivedChapters.remove(at: idx)
            c.archivedAt = nil
            c.trashedAt = ts
            c.updatedAt = ts
            c.dirty = true
            d.trashedChapters.insert(c, at: 0)
        }
    }

    public func restoreArchivedPage(wrapperId: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.archivedPages.firstIndex(where: { $0.id == wrapperId }) else { return }
            let entry = d.archivedPages.remove(at: idx)
            restoreWrappedPage(&d, entry: entry, ts: ts)
        }
    }

    public func moveArchivedPageToTrash(wrapperId: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.archivedPages.firstIndex(where: { $0.id == wrapperId }) else { return }
            var entry = d.archivedPages.remove(at: idx)
            entry.archivedAt = nil
            entry.trashedAt = ts
            entry.updatedAt = ts
            entry.dirty = true
            d.trashedPages.insert(entry, at: 0)
        }
    }

    public func restoreTrashedChapter(id: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.trashedChapters.firstIndex(where: { $0.id == id }) else { return }
            var c = d.trashedChapters.remove(at: idx)
            c.trashedAt = nil
            c.order = d.chapters.count
            c.updatedAt = ts
            c.dirty = true
            d.chapters.append(c)
        }
    }

    public func deleteTrashedChapterPermanently(id: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.trashedChapters.firstIndex(where: { $0.id == id }) else { return }
            let c = d.trashedChapters.remove(at: idx)
            d.deletedIds.append(DeletedTombstone(id: c.id, deletedAt: ts))
            for p in c.pages { d.deletedIds.append(DeletedTombstone(id: p.id, deletedAt: ts)) }
        }
    }

    public func restoreTrashedPage(wrapperId: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.trashedPages.firstIndex(where: { $0.id == wrapperId }) else { return }
            let entry = d.trashedPages.remove(at: idx)
            restoreWrappedPage(&d, entry: entry, ts: ts)
        }
    }

    public func deleteTrashedPagePermanently(wrapperId: String) {
        let ts = NotariumDate.nowISO()
        mutate { d in
            guard let idx = d.trashedPages.firstIndex(where: { $0.id == wrapperId }) else { return }
            let entry = d.trashedPages.remove(at: idx)
            d.deletedIds.append(DeletedTombstone(id: entry.page.id, deletedAt: ts))
        }
    }

    public func emptyTrash() {
        let ts = NotariumDate.nowISO()
        mutate { d in
            for c in d.trashedChapters {
                d.deletedIds.append(DeletedTombstone(id: c.id, deletedAt: ts))
                for p in c.pages { d.deletedIds.append(DeletedTombstone(id: p.id, deletedAt: ts)) }
            }
            for w in d.trashedPages {
                d.deletedIds.append(DeletedTombstone(id: w.page.id, deletedAt: ts))
            }
            d.trashedChapters = []
            d.trashedPages = []
        }
    }

    private func restoreWrappedPage(_ d: inout NotariumData, entry: WrappedPage, ts: String) {
        var restored = entry.page
        restored.updatedAt = ts
        restored.dirty = true

        if let idx = d.chapters.firstIndex(where: { $0.id == entry.originalChapterId })
            ?? d.chapters.firstIndex(where: { $0.title == entry.originalChapterTitle }) {
            d.chapters[idx].pages = insertPageRespectingPin(d.chapters[idx].pages, newPage: restored)
            d.chapters[idx].updatedAt = ts
            d.chapters[idx].dirty = true
        } else {
            let recreated = Chapter(
                id: entry.originalChapterId ?? UUID().uuidString.lowercased(),
                title: entry.originalChapterTitle.isEmpty ? "Obnovené poznámky" : entry.originalChapterTitle,
                pages: [restored],
                order: d.chapters.count,
                updatedAt: ts,
                dirty: true
            )
            d.chapters.append(recreated)
        }
    }

    // MARK: - Settings & Export / Import

    public func selectTheme(_ mode: NotariumThemeMode) {
        mutate { d in d.theme = mode }
    }

    public func setUIScale(_ scale: Double) {
        let clamped = (round(min(max(scale, 0.85), 1.40) * 20.0) / 20.0)
        uiScale = clamped
        defaults.set(clamped, forKey: PrefKeys.uiScale)
    }

    public func exportJSONString() -> String {
        (try? NotariumJSONCodec.encode(data)) ?? "{}"
    }

    public func importJSONString(_ raw: String) -> Result<Void, Error> {
        do {
            var decoded = try NotariumJSONCodec.decode(raw)
            let ts = NotariumDate.nowISO()
            decoded.updatedAt = ts
            for ci in decoded.chapters.indices {
                decoded.chapters[ci].updatedAt = ts
                decoded.chapters[ci].dirty = true
                for pi in decoded.chapters[ci].pages.indices {
                    decoded.chapters[ci].pages[pi].updatedAt = ts
                    decoded.chapters[ci].pages[pi].dirty = true
                }
                decoded.chapters[ci].pages = NotariumMerger.normalizeChapterPages(decoded.chapters[ci].pages)
            }
            cloudInitialized = true
            defaults.set(true, forKey: PrefKeys.cloudInitialized)
            mutate { d in d = decoded }
            showToast("Data byla úspěšně importována.")
            return .success(())
        } catch {
            return .failure(error)
        }
    }
}

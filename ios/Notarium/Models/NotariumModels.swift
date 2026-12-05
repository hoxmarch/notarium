import Foundation

public let epochZeroISO = "1970-01-01T00:00:00.000Z"

public enum NotariumDate {
    private static let isoWithFraction: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()

    private static let isoPlain: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime]
        return f
    }()

    public static func nowISO() -> String {
        isoWithFraction.string(from: Date())
    }

    public static func parseMillis(_ iso: String?) -> Int64 {
        guard let raw = iso, !raw.isEmpty else { return 0 }
        if let d = isoWithFraction.date(from: raw) {
            return Int64(d.timeIntervalSince1970 * 1000.0)
        }
        if let d = isoPlain.date(from: raw) {
            return Int64(d.timeIntervalSince1970 * 1000.0)
        }
        return 0
    }
}

public enum PageType: String, Codable, CaseIterable, Hashable {
    case text = "text"
    case todo = "todo"

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = (try? container.decode(String.self)) ?? "text"
        self = raw == "todo" ? .todo : .text
    }
}

public enum NotariumThemeMode: String, Codable, CaseIterable, Identifiable, Hashable {
    case `default` = "default"
    case sage = "sage"
    case peach = "peach"
    case cocoa = "cocoa"

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .default: return "Teplý krém"
        case .sage: return "Šalvěj"
        case .peach: return "Broskvový"
        case .cocoa: return "Kakao (tmavý)"
        }
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = (try? container.decode(String.self)) ?? "default"
        self = NotariumThemeMode(rawValue: raw) ?? .default
    }
}

public enum SyncStatus: String, Equatable {
    case offline = "Offline"
    case syncing = "Synchronizuji..."
    case synced = "Uloženo v trezoru (E2EE)"
}

public struct TodoItem: Codable, Identifiable, Equatable, Hashable {
    public var id: String
    public var text: String
    public var done: Bool
    public var order: Int
    public var updatedAt: String
    public var dirty: Bool

    public init(
        id: String = UUID().uuidString.lowercased(),
        text: String,
        done: Bool = false,
        order: Int = 0,
        updatedAt: String = NotariumDate.nowISO(),
        dirty: Bool = false
    ) {
        self.id = id
        self.text = text
        self.done = done
        self.order = order
        self.updatedAt = updatedAt
        self.dirty = dirty
    }

    private enum CodingKeys: String, CodingKey {
        case id, text, done, order, updatedAt, dirty
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = (try? c.decode(String.self, forKey: .id)).flatMap { $0.isEmpty ? nil : $0 } ?? UUID().uuidString.lowercased()
        self.text = (try? c.decode(String.self, forKey: .text)) ?? ""
        self.done = (try? c.decode(Bool.self, forKey: .done)) ?? false
        self.order = (try? c.decode(Int.self, forKey: .order)) ?? 0
        self.updatedAt = (try? c.decode(String.self, forKey: .updatedAt)).flatMap { NotariumDate.parseMillis($0) > 0 ? $0 : nil } ?? NotariumDate.nowISO()
        self.dirty = (try? c.decode(Bool.self, forKey: .dirty)) ?? false
    }
}

public struct Page: Codable, Identifiable, Equatable, Hashable {
    public var id: String
    public var title: String
    public var type: PageType
    public var content: String
    public var todos: [TodoItem]
    public var order: Int
    public var pinned: Bool
    public var updatedAt: String
    public var dirty: Bool

    public init(
        id: String = UUID().uuidString.lowercased(),
        title: String,
        type: PageType = .text,
        content: String = "",
        todos: [TodoItem] = [],
        order: Int = 0,
        pinned: Bool = false,
        updatedAt: String = NotariumDate.nowISO(),
        dirty: Bool = false
    ) {
        self.id = id
        self.title = title
        self.type = type
        self.content = content
        self.todos = todos
        self.order = order
        self.pinned = pinned
        self.updatedAt = updatedAt
        self.dirty = dirty
    }

    private enum CodingKeys: String, CodingKey {
        case id, title, type, content, todos, order, pinned, updatedAt, dirty
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = (try? c.decode(String.self, forKey: .id)).flatMap { $0.isEmpty ? nil : $0 } ?? UUID().uuidString.lowercased()
        self.title = (try? c.decode(String.self, forKey: .title)) ?? ""
        self.type = (try? c.decode(PageType.self, forKey: .type)) ?? .text
        self.content = (try? c.decode(String.self, forKey: .content)) ?? ""
        self.todos = (try? c.decode([TodoItem].self, forKey: .todos)) ?? []
        self.order = (try? c.decode(Int.self, forKey: .order)) ?? 0
        self.pinned = (try? c.decode(Bool.self, forKey: .pinned)) ?? false
        self.updatedAt = (try? c.decode(String.self, forKey: .updatedAt)).flatMap { NotariumDate.parseMillis($0) > 0 ? $0 : nil } ?? NotariumDate.nowISO()
        self.dirty = (try? c.decode(Bool.self, forKey: .dirty)) ?? false
    }
}

public struct Chapter: Codable, Identifiable, Equatable, Hashable {
    public var id: String
    public var title: String
    public var pages: [Page]
    public var order: Int
    public var archivedAt: String?
    public var trashedAt: String?
    public var updatedAt: String
    public var dirty: Bool

    public init(
        id: String = UUID().uuidString.lowercased(),
        title: String,
        pages: [Page] = [],
        order: Int = 0,
        archivedAt: String? = nil,
        trashedAt: String? = nil,
        updatedAt: String = NotariumDate.nowISO(),
        dirty: Bool = false
    ) {
        self.id = id
        self.title = title
        self.pages = pages
        self.order = order
        self.archivedAt = archivedAt
        self.trashedAt = trashedAt
        self.updatedAt = updatedAt
        self.dirty = dirty
    }

    private enum CodingKeys: String, CodingKey {
        case id, title, pages, order, archivedAt, trashedAt, updatedAt, dirty
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = (try? c.decode(String.self, forKey: .id)).flatMap { $0.isEmpty ? nil : $0 } ?? UUID().uuidString.lowercased()
        self.title = (try? c.decode(String.self, forKey: .title)) ?? "Bez názvu"
        self.pages = (try? c.decode([Page].self, forKey: .pages)) ?? []
        self.order = (try? c.decode(Int.self, forKey: .order)) ?? 0
        self.archivedAt = try? c.decodeIfPresent(String.self, forKey: .archivedAt)
        self.trashedAt = try? c.decodeIfPresent(String.self, forKey: .trashedAt)
        self.updatedAt = (try? c.decode(String.self, forKey: .updatedAt)).flatMap { NotariumDate.parseMillis($0) > 0 ? $0 : nil } ?? NotariumDate.nowISO()
        self.dirty = (try? c.decode(Bool.self, forKey: .dirty)) ?? false
    }
}

public struct WrappedPage: Codable, Identifiable, Equatable, Hashable {
    public var id: String
    public var originalChapterId: String?
    public var originalChapterTitle: String
    public var archivedAt: String?
    public var trashedAt: String?
    public var updatedAt: String
    public var dirty: Bool
    public var page: Page

    public init(
        id: String = UUID().uuidString.lowercased(),
        originalChapterId: String?,
        originalChapterTitle: String,
        archivedAt: String? = nil,
        trashedAt: String? = nil,
        updatedAt: String = NotariumDate.nowISO(),
        dirty: Bool = false,
        page: Page
    ) {
        self.id = id
        self.originalChapterId = originalChapterId
        self.originalChapterTitle = originalChapterTitle
        self.archivedAt = archivedAt
        self.trashedAt = trashedAt
        self.updatedAt = updatedAt
        self.dirty = dirty
        self.page = page
    }

    private enum CodingKeys: String, CodingKey {
        case id, originalChapterId, originalChapterTitle, archivedAt, trashedAt, updatedAt, dirty, page
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let decodedPage = (try? c.decode(Page.self, forKey: .page)) ?? Page(title: "Bez názvu")
        self.id = (try? c.decode(String.self, forKey: .id)).flatMap { $0.isEmpty ? nil : $0 } ?? UUID().uuidString.lowercased()
        self.originalChapterId = try? c.decodeIfPresent(String.self, forKey: .originalChapterId)
        self.originalChapterTitle = (try? c.decode(String.self, forKey: .originalChapterTitle)) ?? "Neznámá"
        self.archivedAt = try? c.decodeIfPresent(String.self, forKey: .archivedAt)
        self.trashedAt = try? c.decodeIfPresent(String.self, forKey: .trashedAt)
        self.updatedAt = (try? c.decode(String.self, forKey: .updatedAt)).flatMap { NotariumDate.parseMillis($0) > 0 ? $0 : nil } ?? decodedPage.updatedAt
        self.dirty = (try? c.decode(Bool.self, forKey: .dirty)) ?? false
        self.page = decodedPage
    }
}

public struct DeletedTombstone: Codable, Equatable, Hashable {
    public var id: String
    public var deletedAt: String

    public init(id: String, deletedAt: String) {
        self.id = id
        self.deletedAt = deletedAt
    }
}

public struct NotariumData: Codable, Equatable {
    public var schemaVersion: Int
    public var updatedAt: String
    public var theme: NotariumThemeMode
    public var chapters: [Chapter]
    public var archivedChapters: [Chapter]
    public var archivedPages: [WrappedPage]
    public var trashedChapters: [Chapter]
    public var trashedPages: [WrappedPage]
    public var deletedIds: [DeletedTombstone]

    public init(
        schemaVersion: Int = 1,
        updatedAt: String = epochZeroISO,
        theme: NotariumThemeMode = .default,
        chapters: [Chapter] = [],
        archivedChapters: [Chapter] = [],
        archivedPages: [WrappedPage] = [],
        trashedChapters: [Chapter] = [],
        trashedPages: [WrappedPage] = [],
        deletedIds: [DeletedTombstone] = []
    ) {
        self.schemaVersion = schemaVersion
        self.updatedAt = updatedAt
        self.theme = theme
        self.chapters = chapters
        self.archivedChapters = archivedChapters
        self.archivedPages = archivedPages
        self.trashedChapters = trashedChapters
        self.trashedPages = trashedPages
        self.deletedIds = deletedIds
    }

    private enum CodingKeys: String, CodingKey {
        case schemaVersion, updatedAt, theme, chapters, archivedChapters, archivedPages, trashedChapters, trashedPages, deletedIds
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.schemaVersion = (try? c.decode(Int.self, forKey: .schemaVersion)) ?? 1
        self.updatedAt = (try? c.decode(String.self, forKey: .updatedAt)).flatMap { NotariumDate.parseMillis($0) > 0 ? $0 : nil } ?? epochZeroISO
        self.theme = (try? c.decode(NotariumThemeMode.self, forKey: .theme)) ?? .default
        self.chapters = try c.decode([Chapter].self, forKey: .chapters)
        self.archivedChapters = (try? c.decode([Chapter].self, forKey: .archivedChapters)) ?? []
        self.archivedPages = (try? c.decode([WrappedPage].self, forKey: .archivedPages)) ?? []
        self.trashedChapters = (try? c.decode([Chapter].self, forKey: .trashedChapters)) ?? []
        self.trashedPages = (try? c.decode([WrappedPage].self, forKey: .trashedPages)) ?? []
        self.deletedIds = (try? c.decode([DeletedTombstone].self, forKey: .deletedIds)) ?? []
    }

    public var isEmpty: Bool {
        chapters.isEmpty &&
            archivedChapters.isEmpty &&
            archivedPages.isEmpty &&
            trashedChapters.isEmpty &&
            trashedPages.isEmpty &&
            deletedIds.isEmpty
    }

    public var hasDirtyChanges: Bool {
        chapters.contains { c in c.dirty || c.pages.contains { p in p.dirty || p.todos.contains { $0.dirty } } } ||
            archivedChapters.contains { $0.dirty } ||
            archivedPages.contains { $0.dirty || $0.page.dirty } ||
            trashedChapters.contains { $0.dirty } ||
            trashedPages.contains { $0.dirty || $0.page.dirty }
    }
}

public enum NotariumJSONCodec {
    public static func encode(_ data: NotariumData) throws -> String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        let raw = try encoder.encode(data)
        return String(data: raw, encoding: .utf8) ?? "{}"
    }

    public static func decode(_ json: String) throws -> NotariumData {
        guard let raw = json.data(using: .utf8) else {
            throw NSError(domain: "NotariumJSON", code: 1, userInfo: [NSLocalizedDescriptionKey: "Neplatné UTF-8 kódování JSON souboru."])
        }
        return try JSONDecoder().decode(NotariumData.self, from: raw)
    }
}

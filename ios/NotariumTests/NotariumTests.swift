import XCTest
@testable import Notarium

final class NotariumTests: XCTestCase {

    func testJSONCodecRoundTripPreservesAllDataAndPinFlag() throws {
        let ts = "2026-12-05T10:00:00.000Z"
        let original = NotariumData(
            schemaVersion: 1,
            updatedAt: ts,
            theme: .cocoa,
            chapters: [
                Chapter(
                    id: "c1",
                    title: "Čtenářský deník",
                    pages: [
                        Page(id: "p1", title: "2026", type: .text, content: "1. Honor Harrington\n2. Divocí a zlí", order: 0, pinned: true, updatedAt: ts),
                        Page(id: "p2", title: "Úkoly", type: .todo, content: "", todos: [TodoItem(id: "t1", text: "Koupit kávu", done: true, order: 0, updatedAt: ts)], order: 1, pinned: false, updatedAt: ts)
                    ],
                    order: 0,
                    updatedAt: ts
                )
            ]
        )

        let json = try NotariumJSONCodec.encode(original)
        XCTAssertFalse(json.contains("\\/"), "JSON nemá escapovat lomítka")
        let decoded = try NotariumJSONCodec.decode(json)

        XCTAssertEqual(decoded.theme, .cocoa)
        XCTAssertEqual(decoded.chapters.count, 1)
        XCTAssertEqual(decoded.chapters[0].title, "Čtenářský deník")
        XCTAssertTrue(decoded.chapters[0].pages[0].pinned)
        XCTAssertFalse(decoded.chapters[0].pages[1].pinned)
        XCTAssertEqual(decoded.chapters[0].pages[1].todos[0].text, "Koupit kávu")
    }

    func testEmptyDeviceNeverOverwritesOlderCloudBackup() {
        let older = "2026-11-20T08:00:00.000Z"
        let newer = "2099-01-01T00:00:00.000Z"

        let emptyLocal = NotariumData(updatedAt: newer, theme: .default, chapters: [])
        let remoteCloud = NotariumData(
            updatedAt: older,
            theme: .sage,
            chapters: [
                Chapter(
                    id: "cloud-c1",
                    title: "Cloudová kapitola",
                    pages: [Page(id: "cloud-p1", title: "Důležitá poznámka", content: "Obsah v trezoru", pinned: true, updatedAt: older)],
                    order: 0,
                    updatedAt: older
                )
            ]
        )

        let merged = NotariumMerger.merge(local: emptyLocal, remote: remoteCloud)
        XCTAssertEqual(merged.theme, .sage)
        XCTAssertEqual(merged.chapters.count, 1)
        XCTAssertEqual(merged.chapters[0].title, "Cloudová kapitola")
        XCTAssertTrue(merged.chapters[0].pages[0].pinned)
    }

    func testMergeLastWriteWinsTombstonesAndSinglePinInvariant() {
        let t1 = "2026-11-28T10:00:00.000Z"
        let t2 = "2026-11-28T12:00:00.000Z"
        let tDel = "2026-11-28T13:00:00.000Z"

        let local = NotariumData(
            updatedAt: t2,
            theme: .peach,
            chapters: [
                Chapter(
                    id: "c1",
                    title: "Lokální kapitola",
                    pages: [
                        Page(id: "p1", title: "Starý pin", order: 0, pinned: true, updatedAt: t1),
                        Page(id: "p2", title: "Nový pin", order: 1, pinned: true, updatedAt: t2)
                    ],
                    order: 0,
                    updatedAt: t2,
                    dirty: true
                )
            ],
            deletedIds: [DeletedTombstone(id: "p-del", deletedAt: tDel)]
        )

        let remote = NotariumData(
            updatedAt: t1,
            theme: .default,
            chapters: [
                Chapter(
                    id: "c1",
                    title: "Starší název",
                    pages: [
                        Page(id: "p-del", title: "Smazaná", order: 0, updatedAt: t1),
                        Page(id: "p-remote", title: "Ze serveru", order: 1, updatedAt: t2)
                    ],
                    order: 0,
                    updatedAt: t1
                )
            ]
        )

        let merged = NotariumMerger.merge(local: local, remote: remote)
        XCTAssertEqual(merged.theme, .peach)
        XCTAssertEqual(merged.chapters[0].title, "Lokální kapitola")
        let pages = merged.chapters[0].pages
        XCTAssertFalse(pages.contains { $0.id == "p-del" })
        XCTAssertTrue(pages.contains { $0.id == "p-remote" })
        XCTAssertEqual(pages[0].id, "p2", "Novější připnutá poznámka musí být na 1. pozici")
        XCTAssertTrue(pages[0].pinned)
        XCTAssertEqual(pages.filter { $0.pinned }.count, 1, "V kapitole smí být max. 1 připnutá poznámka")
    }

    func testE2EEEncryptDecryptWrongPassphraseAndTamperDetection() throws {
        let pass = "TajnéHesloPřílišŽluťoučký2026!"
        let payload = #"{"title":"Čtenářský deník","note":"1. Stanice Bazilišek"}"#

        let encrypted = try NotariumCrypto.encryptJSON(payload, passphrase: pass)
        XCTAssertFalse(encrypted.contains("Čtenářský deník"))
        XCTAssertFalse(encrypted.contains("Stanice Bazilišek"))

        let decrypted = try NotariumCrypto.decryptJSON(encrypted, passphrase: pass)
        XCTAssertEqual(decrypted, payload)

        XCTAssertThrowsError(try NotariumCrypto.decryptJSON(encrypted, passphrase: "SpatneHeslo"))

        var dict = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(encrypted.utf8)) as? [String: Any])
        let ct = try XCTUnwrap(dict["ciphertext"] as? String)
        dict["ciphertext"] = (ct.first == "A" ? "B" : "A") + String(ct.dropFirst())
        let tamperedData = try JSONSerialization.data(withJSONObject: dict)
        let tampered = try XCTUnwrap(String(data: tamperedData, encoding: .utf8))
        XCTAssertThrowsError(try NotariumCrypto.decryptJSON(tampered, passphrase: pass))
    }

    @MainActor
    func testStoreLifecyclePinCopyArchiveTrashAndExportImport() {
        let store = NotariumStore()
        store.unlockWithoutCloud()

        let c1 = try! XCTUnwrap(store.createChapter(title: "Kapitola 1"))
        let c2 = try! XCTUnwrap(store.createChapter(title: "Kapitola 2"))
        let p1 = try! XCTUnwrap(store.createPage(in: c1.id))
        let p2 = try! XCTUnwrap(store.createPage(in: c1.id))

        // Pin p1 -> posune se na index 0
        store.togglePinPage(chapterId: c1.id, pageId: p1.id)
        let ch1 = store.data.chapters.first { $0.id == c1.id }!
        XCTAssertEqual(ch1.pages.first?.id, p1.id)
        XCTAssertTrue(ch1.pages.first?.pinned == true)

        // Přidání p3 se vloží až pod připnutou p1 (na index 1)
        let p3 = try! XCTUnwrap(store.createPage(in: c1.id))
        let ch1After = store.data.chapters.first { $0.id == c1.id }!
        XCTAssertEqual(ch1After.pages[0].id, p1.id)
        XCTAssertEqual(ch1After.pages[1].id, p3.id)

        // Kopie p1 do c2 musí mít pinned == false
        store.copyPage(sourceChapterId: c1.id, pageId: p1.id, targetChapterId: c2.id)
        let ch2 = store.data.chapters.first { $0.id == c2.id }!
        XCTAssertEqual(ch2.pages.count, 1)
        XCTAssertFalse(ch2.pages[0].pinned)

        // Archiv & Koš & Obnova
        store.archivePage(chapterId: c1.id, pageId: p2.id)
        XCTAssertEqual(store.data.archivedPages.count, 1)
        store.restoreArchivedPage(wrapperId: store.data.archivedPages[0].id)
        XCTAssertEqual(store.data.archivedPages.count, 0)

        store.trashPage(chapterId: c1.id, pageId: p3.id)
        XCTAssertEqual(store.data.trashedPages.count, 1)
        store.emptyTrash()
        XCTAssertEqual(store.data.trashedPages.count, 0)
        XCTAssertTrue(store.data.deletedIds.contains { $0.id == p3.id })

        // Export & Import JSON
        let exported = store.exportJSONString()
        let importRes = store.importJSONString(exported)
        if case .failure(let err) = importRes {
            XCTFail("Import selhal: \(err)")
        }
    }
}

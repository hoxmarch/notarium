import Foundation

func assertTrue(_ cond: Bool, _ msg: String) {
    if !cond {
        fputs("[FAIL] \(msg)\n", stderr)
        exit(1)
    }
}

func assertEqual<T: Equatable>(_ a: T, _ b: T, _ msg: String) {
    if a != b {
        fputs("[FAIL] \(msg): \(a) != \(b)\n", stderr)
        exit(1)
    }
}

@main
struct NotariumIOSCoreTests {
    static func main() {
        // 1. JSON Codec round-trip + Pin up + Czech UTF-8
        let ts1 = "2026-11-29T10:00:00.000Z"
        let ts2 = "2026-11-29T12:00:00.000Z"
        let sample = NotariumData(
            schemaVersion: 1,
            updatedAt: ts2,
            theme: .cocoa,
            chapters: [
                Chapter(
                    id: "c1",
                    title: "Čtenářský deník",
                    pages: [
                        Page(id: "p1", title: "2026", type: .text, content: "1. Honor Harrington\n2. Divocí a zlí", order: 0, pinned: true, updatedAt: ts2),
                        Page(id: "p2", title: "Úkoly", type: .todo, content: "", todos: [TodoItem(id: "t1", text: "Koupit kávu", done: true, order: 0, updatedAt: ts2)], order: 1, pinned: false, updatedAt: ts1)
                    ],
                    order: 0,
                    updatedAt: ts2
                )
            ]
        )
        let encoded = try! NotariumJSONCodec.encode(sample)
        let decoded = try! NotariumJSONCodec.decode(encoded)
        assertEqual(decoded.theme, .cocoa, "Theme round-trip")
        assertEqual(decoded.chapters.count, 1, "Chapters count")
        assertEqual(decoded.chapters[0].pages[0].pinned, true, "Pinned flag preserved")
        assertEqual(decoded.chapters[0].pages[1].todos[0].text, "Koupit kávu", "Todo UTF-8 preserved")
        print("[PASS] 1. JSON Codec round-trip (diakritika, To-Do, Pin up)")

        // 2. Empty local device with fresher timestamp NEVER overwrites older cloud backup
        let emptyNewer = NotariumData(updatedAt: "2099-01-01T00:00:00.000Z", theme: .default, chapters: [])
        let mergedEmpty = NotariumMerger.merge(local: emptyNewer, remote: sample)
        assertEqual(mergedEmpty.theme, .cocoa, "Empty device adopts cloud theme")
        assertEqual(mergedEmpty.chapters.count, 1, "Empty device adopts cloud chapters")
        assertEqual(mergedEmpty.chapters[0].title, "Čtenářský deník", "Empty device adopts cloud content")
        print("[PASS] 2. Ochrana nového zařízení (prázdná DB nepřepíše starší zálohu)")

        // 3. Pin up conflict resolution: max 1 pinned per chapter at index 0 (newest updatedAt wins)
        let conflictChap = Chapter(
            id: "c-pin",
            title: "Pin Test",
            pages: [
                Page(id: "p-old", title: "Starší pin", order: 0, pinned: true, updatedAt: ts1),
                Page(id: "p-new", title: "Novější pin", order: 1, pinned: true, updatedAt: ts2)
            ],
            order: 0,
            updatedAt: ts2
        )
        let conflictData = NotariumData(updatedAt: ts2, chapters: [conflictChap])
        let mergedPin = NotariumMerger.merge(local: conflictData, remote: conflictData)
        let pages = mergedPin.chapters[0].pages
        assertEqual(pages[0].id, "p-new", "Novější pin musí být na 1. pozici")
        assertTrue(pages[0].pinned, "Novější pin zůstává připnutý")
        assertTrue(!pages[1].pinned, "Starší pin musí být automaticky odepnutý")
        print("[PASS] 3. Pin up LWW řešení konfliktů (max 1 připnutá poznámka na 1. pozici)")

        // 4. E2EE AES-256-GCM + PBKDF2-SHA256 (310 000 iterací) round-trip + wrong passphrase + tamper detection
        let pass = "TajnéHesloPřílišŽluťoučký2026!"
        let encrypted = try! NotariumCrypto.encryptJSON(encoded, passphrase: pass)
        assertTrue(!encrypted.contains("Čtenářský deník"), "Ciphertext nesmí obsahovat plaintext")
        assertTrue(!encrypted.contains("Honor Harrington"), "Ciphertext nesmí obsahovat plaintext")

        let decrypted = try! NotariumCrypto.decryptJSON(encrypted, passphrase: pass)
        let decodedDecrypted = try! NotariumJSONCodec.decode(decrypted)
        assertEqual(decodedDecrypted.chapters[0].pages[0].content, sample.chapters[0].pages[0].content, "Decrypted content matches")

        var wrongPassFailed = false
        do {
            _ = try NotariumCrypto.decryptJSON(encrypted, passphrase: "SpatneHeslo999")
        } catch {
            wrongPassFailed = true
        }
        assertTrue(wrongPassFailed, "Špatné heslo musí selhat při dešifrování")

        // Tampered ciphertext
        var tamperFailed = false
        if let rawData = encrypted.data(using: .utf8),
           var dict = try? JSONSerialization.jsonObject(with: rawData) as? [String: Any],
           let ct = dict["ciphertext"] as? String {
            let flipped = (ct.first == "A" ? "B" : "A") + String(ct.dropFirst())
            dict["ciphertext"] = flipped
            let tamperedData = try! JSONSerialization.data(withJSONObject: dict)
            let tamperedStr = String(data: tamperedData, encoding: .utf8)!
            do {
                _ = try NotariumCrypto.decryptJSON(tamperedStr, passphrase: pass)
            } catch {
                tamperFailed = true
            }
        }
        assertTrue(tamperFailed, "Pozměněný ciphertext musí selhat na AES-GCM integritě")
        print("[PASS] 4. E2EE AES-256-GCM + PBKDF2-SHA256 round-trip, odmítnutí chybného hesla i manipulace")

        // 5. Vault repo normalization
        assertEqual(VaultConfig.normalizeRepo("https://github.com/hoxmarch/vault-notarium.git"), "hoxmarch/vault-notarium", "Repo URL normalization")
        assertTrue(VaultConfig.isValidRepo("hoxmarch/vault-notarium"), "Valid repo")
        assertTrue(!VaultConfig.isValidRepo("badrepo"), "Invalid repo rejected")
        print("[PASS] 5. Normalizace a validace GitHub repozitáře")

        print("\nVŠECHNY iOS SWIFT TESTY PROŠLY ÚSPĚŠNĚ!")
    }
}

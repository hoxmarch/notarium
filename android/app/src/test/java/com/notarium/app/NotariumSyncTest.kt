package com.notarium.app

import com.notarium.app.data.DefaultSeedData
import com.notarium.app.data.json.NotariumJsonCodec
import com.notarium.app.data.model.Chapter
import com.notarium.app.data.model.DeletedTombstone
import com.notarium.app.data.model.NotariumData
import com.notarium.app.data.model.NotariumThemeMode
import com.notarium.app.data.model.Page
import com.notarium.app.data.model.PageType
import com.notarium.app.data.sync.NotariumCrypto
import com.notarium.app.data.sync.NotariumMerger
import com.notarium.app.data.sync.VaultConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class NotariumSyncTest {

    @Test
    fun jsonCodecRoundTripPreservesAllData() {
        val original = DefaultSeedData.create()
        val json = NotariumJsonCodec.encode(original)
        val decoded = NotariumJsonCodec.decode(json)

        assertEquals(original.chapters.size, decoded.chapters.size)
        assertEquals(original.archivedPages.size, decoded.archivedPages.size)
        assertEquals(original.theme, decoded.theme)
        assertEquals(original.chapters[1].pages[0].title, decoded.chapters[1].pages[0].title)
    }

    @Test
    fun mergeLastWriteWinsAndRespectsTombstones() {
        val older = "2026-11-28T10:00:00Z"
        val newer = "2026-11-28T12:00:00Z"
        val deletedAt = "2026-11-28T13:00:00Z"

        val local = NotariumData(
            updatedAt = newer,
            theme = NotariumThemeMode.SAGE,
            chapters = listOf(
                Chapter(
                    id = "c1",
                    title = "Lokální název",
                    order = 0,
                    updatedAt = newer,
                    dirty = true,
                    pages = listOf(
                        Page(id = "p1", title = "Novější lokální", type = PageType.TEXT, content = "A", order = 0, updatedAt = newer, dirty = true)
                    )
                )
            ),
            deletedIds = listOf(DeletedTombstone("p-deleted", deletedAt))
        )

        val remote = NotariumData(
            updatedAt = older,
            theme = NotariumThemeMode.DEFAULT,
            chapters = listOf(
                Chapter(
                    id = "c1",
                    title = "Starší vzdálený název",
                    order = 0,
                    updatedAt = older,
                    pages = listOf(
                        Page(id = "p1", title = "Starší vzdálená", type = PageType.TEXT, content = "B", order = 0, updatedAt = older),
                        Page(id = "p-deleted", title = "Má být smazána", type = PageType.TEXT, content = "X", order = 1, updatedAt = older),
                        Page(id = "p-remote-only", title = "Ze serveru", type = PageType.TEXT, content = "R", order = 2, updatedAt = newer)
                    )
                )
            )
        )

        val merged = NotariumMerger.merge(local, remote)
        assertEquals(NotariumThemeMode.SAGE, merged.theme)
        assertEquals("Lokální název", merged.chapters.first().title)
        assertFalse(merged.chapters.first().dirty)
        val pageIds = merged.chapters.first().pages.map { it.id }
        assertTrue(pageIds.contains("p1"))
        assertTrue(pageIds.contains("p-remote-only"))
        assertFalse(pageIds.contains("p-deleted"))
        assertEquals("Novější lokální", merged.chapters.first().pages.first { it.id == "p1" }.title)
    }

    @Test
    fun emptyLocalDeviceNeverOverwritesOlderCloudBackup() {
        val cloudOlder = "2026-11-20T08:00:00Z"
        val deviceNewer = "2026-11-29T12:55:00Z"

        val emptyLocalWithFreshTimestamp = NotariumData(
            updatedAt = deviceNewer,
            theme = NotariumThemeMode.DEFAULT,
            chapters = emptyList()
        )
        val cloudBackup = NotariumData(
            updatedAt = cloudOlder,
            theme = NotariumThemeMode.COCOA,
            chapters = listOf(
                Chapter(
                    id = "cloud-c1",
                    title = "Moje reálné poznámky",
                    order = 0,
                    updatedAt = cloudOlder,
                    pages = listOf(
                        Page(
                            id = "cloud-p1",
                            title = "Důležitá stránka",
                            type = PageType.TEXT,
                            content = "Data v cloudu",
                            order = 0,
                            updatedAt = cloudOlder
                        )
                    )
                )
            )
        )

        val merged = NotariumMerger.merge(emptyLocalWithFreshTimestamp, cloudBackup)
        assertEquals(NotariumThemeMode.COCOA, merged.theme)
        assertEquals(1, merged.chapters.size)
        assertEquals("Moje reálné poznámky", merged.chapters.first().title)
        assertEquals("Důležitá stránka", merged.chapters.first().pages.first().title)
    }

    @Test
    fun e2eeEncryptDecryptRoundTripPreservesCzechUtf8AndHidesPlaintext() {
        val original = DefaultSeedData.create()
        val plainJson = NotariumJsonCodec.encode(original)
        val passphrase = "TajnéHesloPřílišŽluťoučký2026!"

        val encrypted = NotariumCrypto.encryptJson(plainJson, passphrase)
        assertFalse("Zašifrovaná obálka nesmí obsahovat nešifrovaný text", encrypted.contains("Osobní poznámky"))
        assertFalse("Zašifrovaná obálka nesmí obsahovat nešifrovaný text", encrypted.contains("Plány na víkend"))

        val env = JSONObject(encrypted)
        assertEquals(1, env.getInt("v"))
        assertEquals("AES-256-GCM", env.getString("alg"))
        assertEquals("PBKDF2-SHA256", env.getString("kdf"))
        assertEquals(310_000, env.getInt("iterations"))

        val decryptedJson = NotariumCrypto.decryptJson(encrypted, passphrase)
        val decoded = NotariumJsonCodec.decode(decryptedJson)
        assertEquals(original.chapters.size, decoded.chapters.size)
        assertEquals(original.chapters[0].title, decoded.chapters[0].title)
    }

    @Test
    fun e2eeRejectsWrongPassphraseAndTamperedCiphertext() {
        val encrypted = NotariumCrypto.encryptJson("""{"hello":"svět"}""", "SpravneHeslo123")

        try {
            NotariumCrypto.decryptJson(encrypted, "SpatneHeslo999")
            fail("Špatné heslo muselo vyhodit výjimku")
        } catch (ex: IllegalStateException) {
            assertTrue(ex.message!!.contains("rozšifrovat"))
        }

        val tampered = JSONObject(encrypted).apply {
            val orig = getString("ciphertext")
            val flipped = (if (orig[0] == 'A') 'B' else 'A') + orig.substring(1)
            put("ciphertext", flipped)
        }.toString()

        try {
            NotariumCrypto.decryptJson(tampered, "SpravneHeslo123")
            fail("Pozměněný ciphertext musel selhat na AES-GCM integritě")
        } catch (ex: IllegalStateException) {
            assertTrue(ex.message!!.contains("rozšifrovat"))
        }
    }

    @Test
    fun vaultRepoNormalizationAndValidation() {
        assertEquals("hoxmarch/vault-notarium", VaultConfig.normalizeRepo("https://github.com/hoxmarch/vault-notarium.git"))
        assertEquals("hoxmarch/vault-notarium", VaultConfig.normalizeRepo("  hoxmarch/vault-notarium/ "))
        assertTrue(VaultConfig.isValidRepo("hoxmarch/vault-notarium"))
        assertFalse(VaultConfig.isValidRepo("invalid-repo"))
    }

    @Test
    fun pinUpSyncPreservesPinnedFlagAndEnforcesSinglePinnedFirstPerChapter() {
        val t1 = "2026-11-29T10:00:00Z"
        val t2 = "2026-11-29T12:00:00Z"

        val local = NotariumData(
            updatedAt = t2,
            chapters = listOf(
                Chapter(
                    id = "c1",
                    title = "Čtenářský deník",
                    order = 0,
                    updatedAt = t2,
                    pages = listOf(
                        Page(id = "p-old-pin", title = "2025", pinned = true, order = 0, updatedAt = t1),
                        Page(id = "p-new-pin", title = "2026", pinned = true, order = 1, updatedAt = t2)
                    )
                )
            )
        )
        val encoded = NotariumJsonCodec.encode(local)
        val decoded = NotariumJsonCodec.decode(encoded)
        assertTrue(decoded.chapters[0].pages[1].pinned)

        val merged = NotariumMerger.merge(local, decoded)
        val pages = merged.chapters[0].pages
        assertEquals("p-new-pin", pages[0].id)
        assertTrue("Novější připnutá stránka musí zůstat připnutá na 1. pozici", pages[0].pinned)
        assertEquals(0, pages[0].order)
        assertFalse("Starší připnutá stránka musí být automaticky odepnuta", pages[1].pinned)
        assertEquals(1, pages[1].order)
    }

    @Test
    fun dirtyLocalEditNeverOverwrittenByNewerRemoteCreatesConflictCopy() {
        val localOlderTs = "2026-12-01T10:00:00Z"
        val remoteNewerTs = "2026-12-01T12:00:00Z"

        val local = NotariumData(
            updatedAt = localOlderTs,
            theme = NotariumThemeMode.OCEAN,
            themeDirty = true,
            chapters = listOf(
                Chapter(
                    id = "c1",
                    title = "Pracovní",
                    order = 0,
                    updatedAt = localOlderTs,
                    dirty = true,
                    pages = listOf(
                        Page(
                            id = "p1",
                            title = "Rozpracovaná poznámka",
                            type = PageType.TEXT,
                            content = "Lokální text psaný během synchronizace",
                            order = 0,
                            updatedAt = localOlderTs,
                            dirty = true
                        )
                    )
                )
            )
        )

        val remote = NotariumData(
            updatedAt = remoteNewerTs,
            theme = NotariumThemeMode.MIDNIGHT,
            chapters = listOf(
                Chapter(
                    id = "c1",
                    title = "Pracovní",
                    order = 0,
                    updatedAt = remoteNewerTs,
                    pages = listOf(
                        Page(
                            id = "p1",
                            title = "Rozpracovaná poznámka",
                            type = PageType.TEXT,
                            content = "Novější obsah ze serveru",
                            order = 0,
                            updatedAt = remoteNewerTs
                        )
                    )
                )
            )
        )

        val merged = NotariumMerger.merge(local, remote)
        assertEquals(NotariumThemeMode.OCEAN, merged.theme)
        val pages = merged.chapters.first().pages
        assertEquals(2, pages.size)
        val primary = pages.first { it.id == "p1" }
        val conflict = pages.first { it.id != "p1" }
        assertEquals("Lokální text psaný během synchronizace", primary.content)
        assertTrue(conflict.title.contains("(konflikt ze serveru)"))
        assertEquals("Novější obsah ze serveru", conflict.content)
        assertFalse(conflict.pinned)
    }

    @Test
    fun preserveLocalDirtyKeepsUnsyncedEditsWhileAdoptingRemoteChapters() {
        val t1 = "2026-12-01T10:00:00Z"
        val t2 = "2026-12-01T10:05:00Z"

        val liveLocal = NotariumData(
            updatedAt = t2,
            chapters = listOf(
                Chapter(
                    id = "c1",
                    title = "Moje",
                    order = 0,
                    updatedAt = t2,
                    dirty = true,
                    pages = listOf(
                        Page(id = "p1", title = "Živá editace", content = "Dopsáno za běhu", updatedAt = t2, dirty = true)
                    )
                )
            )
        )
        val remote = NotariumData(
            updatedAt = t1,
            chapters = listOf(
                Chapter(
                    id = "c1",
                    title = "Moje",
                    order = 0,
                    updatedAt = t1,
                    pages = listOf(Page(id = "p1", title = "Živá editace", content = "Starý obsah", updatedAt = t1))
                ),
                Chapter(
                    id = "c-remote",
                    title = "Nová ze serveru",
                    order = 1,
                    updatedAt = t1,
                    pages = listOf(Page(id = "p-r", title = "Serverová", content = "Obsah", updatedAt = t1))
                )
            )
        )

        val merged = NotariumMerger.merge(liveLocal, remote, preserveLocalDirty = true)
        assertEquals(2, merged.chapters.size)
        val localPage = merged.chapters.first { it.id == "c1" }.pages.first { it.id == "p1" }
        assertEquals("Dopsáno za běhu", localPage.content)
        assertTrue("Rozpracovaná lokální úprava musí zůstat označená jako dirty pro navazující sync", localPage.dirty)
        assertTrue(merged.chapters.any { it.id == "c-remote" })
    }

    @Test
    fun allEightThemesRoundTripThroughJsonCodec() {
        assertEquals(8, NotariumThemeMode.entries.size)
        for (mode in NotariumThemeMode.entries) {
            val data = NotariumData(theme = mode)
            val decoded = NotariumJsonCodec.decode(NotariumJsonCodec.encode(data))
            assertEquals("Téma ${mode.wireValue} musí projít JSON serializací", mode, decoded.theme)
        }
    }
}

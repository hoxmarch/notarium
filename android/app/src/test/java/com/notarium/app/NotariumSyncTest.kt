package com.notarium.app

import com.notarium.app.data.DefaultSeedData
import com.notarium.app.data.json.NotariumJsonCodec
import com.notarium.app.data.model.Chapter
import com.notarium.app.data.model.DeletedTombstone
import com.notarium.app.data.model.NotariumData
import com.notarium.app.data.model.NotariumThemeMode
import com.notarium.app.data.model.Page
import com.notarium.app.data.model.PageType
import com.notarium.app.data.sync.NotariumMerger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
}

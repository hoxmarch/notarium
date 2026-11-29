package com.notarium.app.data.json

import com.notarium.app.data.model.Chapter
import com.notarium.app.data.model.DeletedTombstone
import com.notarium.app.data.model.NotariumData
import com.notarium.app.data.model.NotariumThemeMode
import com.notarium.app.data.model.Page
import com.notarium.app.data.model.PageType
import com.notarium.app.data.model.TodoItem
import com.notarium.app.data.model.WrappedPage
import com.notarium.app.data.model.parseIsoMillis
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

object NotariumJsonCodec {

    fun encode(data: NotariumData): String {
        val root = JSONObject()
        root.put("schemaVersion", data.schemaVersion)
        root.put("updatedAt", data.updatedAt)
        root.put("theme", data.theme.wireValue)
        root.put("chapters", encodeChapters(data.chapters))
        root.put("archivedChapters", encodeChapters(data.archivedChapters))
        root.put("archivedPages", encodeWrappedPages(data.archivedPages))
        root.put("trashedChapters", encodeChapters(data.trashedChapters))
        root.put("trashedPages", encodeWrappedPages(data.trashedPages))
        val delArr = JSONArray()
        data.deletedIds.forEach { d ->
            delArr.put(JSONObject().put("id", d.id).put("deletedAt", d.deletedAt))
        }
        root.put("deletedIds", delArr)
        return root.toString(2)
    }

    fun decode(json: String): NotariumData {
        val root = JSONObject(json)
        val now = Instant.now().toString()
        val chaptersArr = root.optJSONArray("chapters")
            ?: throw IllegalArgumentException("Chybí pole 'chapters' v JSON souboru.")

        return NotariumData(
            schemaVersion = root.optInt("schemaVersion", 1),
            updatedAt = validIso(root.optString("updatedAt", ""), now),
            theme = NotariumThemeMode.fromWire(root.optString("theme", "default")),
            chapters = decodeChapters(chaptersArr, now),
            archivedChapters = decodeChapters(root.optJSONArray("archivedChapters"), now),
            archivedPages = decodeWrappedPages(root.optJSONArray("archivedPages"), now),
            trashedChapters = decodeChapters(root.optJSONArray("trashedChapters"), now),
            trashedPages = decodeWrappedPages(root.optJSONArray("trashedPages"), now),
            deletedIds = decodeTombstones(root.optJSONArray("deletedIds"))
        )
    }

    private fun encodeChapters(chapters: List<Chapter>): JSONArray {
        val arr = JSONArray()
        chapters.forEachIndexed { idx, c ->
            val obj = JSONObject()
            obj.put("id", c.id)
            obj.put("title", c.title)
            obj.put("order", idx)
            obj.put("updatedAt", c.updatedAt)
            obj.put("dirty", c.dirty)
            if (c.archivedAt != null) obj.put("archivedAt", c.archivedAt)
            if (c.trashedAt != null) obj.put("trashedAt", c.trashedAt)
            obj.put("pages", encodePages(c.pages))
            arr.put(obj)
        }
        return arr
    }

    private fun encodePages(pages: List<Page>): JSONArray {
        val arr = JSONArray()
        pages.forEachIndexed { idx, p ->
            arr.put(encodePage(p, idx))
        }
        return arr
    }

    private fun encodePage(p: Page, order: Int): JSONObject {
        val obj = JSONObject()
        obj.put("id", p.id)
        obj.put("title", p.title)
        obj.put("type", p.type.wireValue)
        obj.put("content", p.content)
        obj.put("order", order)
        obj.put("pinned", p.pinned)
        obj.put("updatedAt", p.updatedAt)
        obj.put("dirty", p.dirty)
        val todosArr = JSONArray()
        p.todos.forEachIndexed { ti, t ->
            todosArr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("text", t.text)
                    .put("done", t.done)
                    .put("order", ti)
                    .put("updatedAt", t.updatedAt)
                    .put("dirty", t.dirty)
            )
        }
        obj.put("todos", todosArr)
        return obj
    }

    private fun encodeWrappedPages(list: List<WrappedPage>): JSONArray {
        val arr = JSONArray()
        list.forEach { w ->
            val obj = JSONObject()
            obj.put("id", w.id)
            obj.put("originalChapterId", w.originalChapterId ?: JSONObject.NULL)
            obj.put("originalChapterTitle", w.originalChapterTitle)
            if (w.archivedAt != null) obj.put("archivedAt", w.archivedAt)
            if (w.trashedAt != null) obj.put("trashedAt", w.trashedAt)
            obj.put("updatedAt", w.updatedAt)
            obj.put("dirty", w.dirty)
            obj.put("page", encodePage(w.page, w.page.order))
            arr.put(obj)
        }
        return arr
    }

    private fun decodeChapters(arr: JSONArray?, fallbackIso: String): List<Chapter> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    Chapter(
                        id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                        title = obj.optString("title", "Bez názvu"),
                        order = obj.optInt("order", i),
                        archivedAt = obj.optString("archivedAt").takeIf { it.isNotBlank() && it != "null" },
                        trashedAt = obj.optString("trashedAt").takeIf { it.isNotBlank() && it != "null" },
                        updatedAt = validIso(obj.optString("updatedAt", ""), fallbackIso),
                        dirty = obj.optBoolean("dirty", false),
                        pages = decodePages(obj.optJSONArray("pages"), fallbackIso)
                    )
                )
            }
        }
    }

    private fun decodePages(arr: JSONArray?, fallbackIso: String): List<Page> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(decodePage(obj, i, fallbackIso))
            }
        }
    }

    private fun decodePage(obj: JSONObject, defaultOrder: Int, fallbackIso: String): Page {
        val todosArr = obj.optJSONArray("todos")
        val todos = buildList {
            if (todosArr != null) {
                for (i in 0 until todosArr.length()) {
                    val t = todosArr.optJSONObject(i) ?: continue
                    add(
                        TodoItem(
                            id = t.optString("id").ifBlank { UUID.randomUUID().toString() },
                            text = t.optString("text", ""),
                            done = t.optBoolean("done", false),
                            order = t.optInt("order", i),
                            updatedAt = validIso(t.optString("updatedAt", ""), fallbackIso),
                            dirty = t.optBoolean("dirty", false)
                        )
                    )
                }
            }
        }
        return Page(
            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
            title = obj.optString("title", ""),
            type = PageType.fromWire(obj.optString("type", "text")),
            content = obj.optString("content", ""),
            todos = todos,
            order = obj.optInt("order", defaultOrder),
            pinned = obj.optBoolean("pinned", false),
            updatedAt = validIso(obj.optString("updatedAt", ""), fallbackIso),
            dirty = obj.optBoolean("dirty", false)
        )
    }

    private fun decodeWrappedPages(arr: JSONArray?, fallbackIso: String): List<WrappedPage> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pageObj = obj.optJSONObject("page") ?: obj
                val page = decodePage(pageObj, i, fallbackIso)
                add(
                    WrappedPage(
                        id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                        originalChapterId = obj.optString("originalChapterId").takeIf { it.isNotBlank() && it != "null" },
                        originalChapterTitle = obj.optString("originalChapterTitle", "Neznámá"),
                        archivedAt = obj.optString("archivedAt").takeIf { it.isNotBlank() && it != "null" },
                        trashedAt = obj.optString("trashedAt").takeIf { it.isNotBlank() && it != "null" },
                        updatedAt = validIso(obj.optString("updatedAt", ""), page.updatedAt),
                        dirty = obj.optBoolean("dirty", false),
                        page = page
                    )
                )
            }
        }
    }

    private fun decodeTombstones(arr: JSONArray?): List<DeletedTombstone> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val deletedAt = obj.optString("deletedAt")
                if (id.isNotBlank() && deletedAt.isNotBlank()) {
                    add(DeletedTombstone(id = id, deletedAt = deletedAt))
                }
            }
        }
    }

    private fun validIso(raw: String, fallback: String): String =
        if (parseIsoMillis(raw) > 0L) raw else fallback
}

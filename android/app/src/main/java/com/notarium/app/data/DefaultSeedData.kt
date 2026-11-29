package com.notarium.app.data

import com.notarium.app.data.model.Chapter
import com.notarium.app.data.model.NotariumData
import com.notarium.app.data.model.NotariumThemeMode
import com.notarium.app.data.model.Page
import com.notarium.app.data.model.PageType
import com.notarium.app.data.model.TodoItem
import com.notarium.app.data.model.WrappedPage
import java.time.Instant
import java.time.temporal.ChronoUnit

object DefaultSeedData {
    fun create(): NotariumData {
        val now = Instant.now()
        val tNow = now.toString()
        val t1 = now.minus(2, ChronoUnit.HOURS).toString()
        val t2 = now.minus(1, ChronoUnit.DAYS).toString()
        val t3 = now.minus(2, ChronoUnit.DAYS).toString()
        val t4 = now.minus(4, ChronoUnit.DAYS).toString()

        return NotariumData(
            schemaVersion = 1,
            updatedAt = tNow,
            theme = NotariumThemeMode.DEFAULT,
            chapters = listOf(
                Chapter(
                    id = "00000000-0000-4000-8000-000000000001",
                    title = "Projekt Alfa",
                    order = 0,
                    updatedAt = t1,
                    pages = listOf(
                        Page(
                            id = "00000000-0000-4000-8000-000000000101",
                            title = "Architektura systému",
                            type = PageType.TEXT,
                            content = "Hlavní cíl: Bleskový start pod 1 sekundu na webu i Androidu.\n\nKlíčové principy:\n- Lokální úložiště (SQLite / IndexedDB) jako primární zdroj dat.\n- Synchronizace na pozadí bez blokování UI.\n- Pouze dvě úrovně: Kapitoly -> Stránky.",
                            order = 0,
                            updatedAt = t1
                        ),
                        Page(
                            id = "00000000-0000-4000-8000-000000000102",
                            title = "Úkoly pro MVP verzi",
                            type = PageType.TODO,
                            todos = listOf(
                                TodoItem("00000000-0000-4000-8000-000000001001", "Navrhnout minimalistické pastelové UI", true, 0, t2),
                                TodoItem("00000000-0000-4000-8000-000000001002", "Implementovat okamžité lokální ukládání", true, 1, t2),
                                TodoItem("00000000-0000-4000-8000-000000001003", "Připravit Android nativní klient", false, 2, t2)
                            ),
                            order = 1,
                            updatedAt = t2
                        )
                    )
                ),
                Chapter(
                    id = "00000000-0000-4000-8000-000000000002",
                    title = "Osobní poznámky",
                    order = 1,
                    updatedAt = tNow,
                    pages = listOf(
                        Page(
                            id = "00000000-0000-4000-8000-000000000103",
                            title = "Plány na víkend",
                            type = PageType.TEXT,
                            content = "V sobotu ráno vyrazit brzy do hor, dokud je ještě čerstvý vzduch a klid na stezkách. Zastavit se na kávu v malé pražírně pod kopcem.\n\nOdpoledne si vyhradit čas na čtení bez telefonu a večer připravit domácí těstoviny.",
                            order = 0,
                            updatedAt = tNow
                        ),
                        Page(
                            id = "00000000-0000-4000-8000-000000000104",
                            title = "Nápady na dárky",
                            type = PageType.TODO,
                            todos = listOf(
                                TodoItem("00000000-0000-4000-8000-000000002001", "Kniha pro mámu", true, 0, t3),
                                TodoItem("00000000-0000-4000-8000-000000002002", "Lístky na koncert", false, 1, t3),
                                TodoItem("00000000-0000-4000-8000-000000002003", "Výběrová káva z pražírny", false, 2, t3)
                            ),
                            order = 1,
                            updatedAt = t3
                        ),
                        Page(
                            id = "00000000-0000-4000-8000-000000000105",
                            title = "Restaurace k vyzkoušení",
                            type = PageType.TEXT,
                            content = "1. Bistro Na Rohu – skvělé snídaně\n2. Zelená zahrada – sezónní menu\n3. Kavárna v Lese – skořicoví šneci",
                            order = 2,
                            updatedAt = t4
                        ),
                        Page(
                            id = "00000000-0000-4000-8000-000000000106",
                            title = "Četba",
                            type = PageType.TODO,
                            todos = listOf(
                                TodoItem("00000000-0000-4000-8000-000000003001", "Atomové návyky", true, 0, t4),
                                TodoItem("00000000-0000-4000-8000-000000003002", "Hluboká práce", true, 1, t4),
                                TodoItem("00000000-0000-4000-8000-000000003003", "Design pro každý den", false, 2, t4)
                            ),
                            order = 3,
                            updatedAt = t4
                        )
                    )
                ),
                Chapter(
                    id = "00000000-0000-4000-8000-000000000003",
                    title = "Deník",
                    order = 2,
                    updatedAt = t1,
                    pages = listOf(
                        Page(
                            id = "00000000-0000-4000-8000-000000000107",
                            title = "Myšlenky ke konci týdne",
                            type = PageType.TEXT,
                            content = "Zjednodušení nástrojů přináší překvapivý klid. Když aplikace nepotřebuje deset nabídek, člověk se snáz soustředí na myšlenku.",
                            order = 0,
                            updatedAt = t1
                        )
                    )
                )
            ),
            archivedPages = listOf(
                WrappedPage(
                    id = "00000000-0000-4000-8000-000000000201",
                    originalChapterId = "00000000-0000-4000-8000-000000000002",
                    originalChapterTitle = "Osobní poznámky",
                    archivedAt = t4,
                    updatedAt = t4,
                    page = Page(
                        id = "00000000-0000-4000-8000-000000000109",
                        title = "Domácí kváskový chléb",
                        type = PageType.TEXT,
                        content = "500 g hladké chlebové mouky, 340 ml vlažné vody, 100 g aktivního rozkvasu, 11 g soli.",
                        order = 0,
                        updatedAt = t4
                    )
                )
            )
        )
    }
}

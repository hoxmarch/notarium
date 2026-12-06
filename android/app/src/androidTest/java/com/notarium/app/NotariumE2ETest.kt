package com.notarium.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotariumE2ETest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun fullUserJourneyOfflineOnlineSyncAndUI() {
        // 1. První spuštění na prázdném zařízení: zobrazí se cloud-first zámek a FAB je skrytý
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("gate_connect_vault_btn").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("gate_connect_vault_btn").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("fab_add").fetchSemanticsNodes().isEmpty())

        // Potvrzené odemčení bez cloudové zálohy
        composeRule.onNodeWithTag("gate_start_local_btn").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.onAllNodesWithText("Potvrdit").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Potvrdit").performClick()

        // 2. Vytvoření dvou kapitol přes FAB (aby šlo stránku zkopírovat do jiné kapitoly)
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.onAllNodesWithTag("fab_add").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("fab_add").performClick()
        composeRule.onNodeWithTag("new_chapter_input").performTextInput("Cílová kapitola")
        composeRule.onNodeWithTag("save_chapter_btn").performClick()

        composeRule.onNodeWithTag("nav_chapters").performClick()
        composeRule.onNodeWithTag("fab_add").performClick()
        composeRule.onNodeWithTag("new_chapter_input").performTextInput("Testovací kapitola")
        composeRule.onNodeWithTag("save_chapter_btn").performClick()

        // 3. Vytvoření stránky v kapitole, psaní textu a přepnutí na To-Do
        composeRule.onNodeWithTag("fab_add").performClick()
        composeRule.onNodeWithTag("editor_title_input").performTextClearance()
        composeRule.onNodeWithTag("editor_title_input").performTextInput("Mobilní E2E poznámka")
        composeRule.onNodeWithTag("editor_plain_text").performTextInput("První řádek\nDruhý řádek")

        composeRule.onNodeWithTag("mode_todo_btn").performClick()
        composeRule.onNodeWithTag("new_todo_input").performTextInput("Třetí úkol")
        composeRule.onNodeWithTag("new_todo_input").performImeAction()
        composeRule.onNodeWithTag("todo_up_Třetí úkol").performClick()
        composeRule.onNodeWithTag("todo_checkbox_Třetí úkol").performClick()

        // 4. Kontextové menu stránky -> Zkopírovat do vybrané kapitoly
        composeRule.onNodeWithTag("top_bar_more").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.onAllNodesWithText("Zkopírovat do vybrané kapitoly").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Zkopírovat do vybrané kapitoly").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.onAllNodesWithText("Zkopírovat").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Zkopírovat").performClick()

        // 5. Kontextové menu -> Přesunout do archivu
        composeRule.onNodeWithTag("top_bar_more").performClick()
        composeRule.waitUntil(timeoutMillis = 3000) {
            composeRule.onAllNodesWithText("Přesunout do archivu").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Přesunout do archivu").performClick()

        // 6. Změna tématu přes ComboBox, Zvětšení, verze a ověření GitHub trezoru (bez Mock Drive a bez Resetu)
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag("theme_dropdown").performClick()
        composeRule.onNodeWithTag("theme_ocean").performClick()
        composeRule.onNodeWithTag("zoom_reset_btn").performScrollTo().performClick()
        composeRule.onNodeWithTag("zoom_plus_btn").performScrollTo().performClick()
        composeRule.onNodeWithText("105 %").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("vault_save_connect_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_version_text").performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Mock Drive").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Google Drive").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Obnovit výchozí ukázková data").fetchSemanticsNodes().isEmpty())
    }
}

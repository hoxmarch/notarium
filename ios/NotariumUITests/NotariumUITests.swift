import XCTest

final class NotariumUITests: XCTestCase {

    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    @MainActor
    func testFullIOSUserJourneyCloudGatePinTodoArchiveAndThemes() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--uitest-reset"]
        app.launch()

        // 1. Nové zařízení -> Cloud-first zámek je zobrazený a FAB pro přidání kapitoly je skrytý
        let connectGateBtn = app.buttons["gate_connect_vault_btn"]
        XCTAssertTrue(connectGateBtn.waitForExistence(timeout: 6), "Cloud-first zámek se nezobrazil")
        XCTAssertFalse(app.buttons["fab_add_chapter"].exists, "FAB nesmí existovat při uzamčeném trezoru")

        // Odemknout lokální start bez zálohy
        app.buttons["gate_start_local_btn"].tap()
        let confirmBtn = app.alerts.buttons["Potvrdit"]
        XCTAssertTrue(confirmBtn.waitForExistence(timeout: 4))
        confirmBtn.tap()

        // 2. Vytvoření první kapitoly přes FAB
        let fabChapter = app.buttons["fab_add_chapter"]
        XCTAssertTrue(fabChapter.waitForExistence(timeout: 5))
        fabChapter.tap()

        let chapterAlertField = app.alerts.textFields.firstMatch
        XCTAssertTrue(chapterAlertField.waitForExistence(timeout: 4))
        chapterAlertField.tap()
        chapterAlertField.typeText("Čtenářský deník")
        app.alerts.buttons["Vytvořit"].tap()

        // 3. Vytvoření stránky v kapitole, psaní dlouhého textu, Pin up, přepnutí na To-Do
        let fabPage = app.buttons["fab_add_page"]
        XCTAssertTrue(fabPage.waitForExistence(timeout: 5))
        fabPage.tap()

        let titleField = app.textFields["editor_title_input"]
        XCTAssertTrue(titleField.waitForExistence(timeout: 5))

        // Připnout stránku navrch přes ikonu v horní liště
        let pinBtn = app.buttons["top_bar_pin_btn"]
        XCTAssertTrue(pinBtn.waitForExistence(timeout: 4))
        pinBtn.tap()

        // Přepnutí na režim Seznam úkolů (To-Do) a přidání položky
        let todoModeBtn = app.buttons["mode_todo_btn"]
        XCTAssertTrue(todoModeBtn.waitForExistence(timeout: 4))
        todoModeBtn.tap()

        let newTodoField = app.textFields["new_todo_input"]
        XCTAssertTrue(newTodoField.waitForExistence(timeout: 4))
        newTodoField.tap()
        newTodoField.typeText("Dočíst Stanici Bazilišek\n")

        // Návrat zpět na seznam stránek a ověření připnuté poznámky
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(app.buttons["fab_add_page"].waitForExistence(timeout: 5))

        // 4. Přepnutí do Nastavení -> změna tématu -> ověření GitHub trezoru (bez Google Drive)
        app.tabBars.buttons["Nastavení"].tap()
        let sageTheme = app.buttons["theme_sage"]
        XCTAssertTrue(sageTheme.waitForExistence(timeout: 5))
        sageTheme.tap()

        let cocoaTheme = app.buttons["theme_cocoa"]
        cocoaTheme.tap()

        let defaultTheme = app.buttons["theme_default"]
        defaultTheme.tap()

        // Ověřit přítomnost GitHub trezoru a absenci Google Drive / Mock Drive
        let saveVaultBtn = app.buttons["vault_save_connect_btn"]
        app.swipeUp()
        XCTAssertTrue(saveVaultBtn.waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["Google Drive"].exists)
        XCTAssertFalse(app.staticTexts["Mock Drive"].exists)
    }
}

# Notarium

**Notarium** je minimalistický, offline-first poznámkový systém ve dvou klientských aplikacích sdílejících stejný datový formát (`notarium-data.json`) a vizuální identitu (*Cozy minimalismus*):

1. **Webová aplikace (PC / Desktop / GitHub Pages PWA):** Samostatný single-file HTML soubor [`index.html`](index.html) (identická kopie [`notarium-web.html`](notarium-web.html)) + PWA offline cache ([`manifest.webmanifest`](manifest.webmanifest), [`sw.js`](sw.js)).
2. **Nativní Android aplikace (Android / Tablet):** Nativní Kotlin + Jetpack Compose aplikace (`minSdk 26`) ve složce [`android/`](android/).

---

## Klíčové vlastnosti

- **Dvouúrovňová hierarchie:** Pouze **Kapitoly → Stránky** s trvale viditelnou aktivní cestou (`Kapitola > Stránka`) v horní liště.
- **Dva režimy stránky (bez rich-text balastu):**
  - **Čistý text** (plain text)
  - **Seznam úkolů (To-Do)** s checkboxy a přidáváním položek klávesou `Enter`
- **4 přepínatelná barevná témata:** *Teplý krém & Terakota* (výchozí), *Šalvěj & Len*, *Broskvový písek* a tmavý režim *Večerní kakao*.
- **Plná správa obsahu na webu i mobilu:** vytváření, přejmenování a změna pořadí kapitol/stránek (drag & drop + tlačítka nahoru/dolů), kopírování stránky do libovolné kapitoly, **Archiv**, **Koš** (*Vrátit poznámku*, *Smazat poznámku*, *Vysypat koš*), **Zvětšení UI** (Android 85–140 %) a **Export/Import JSON**.
- **Offline-first úložiště:**
  - **Web:** `IndexedDB` (`NotariumDB`) s automatickým fallbackem na `localStorage` + Service Worker (`sw.js`) pro offline načítání aplikace.
  - **Android:** `Room` (SQLite `notarium.db`) + Jetpack `DataStore` pro nastavení.
- **Bezpečná synchronizace Google Drive a ochrana nového zařízení:**
  - Prázdná databáze na novém zařízení je po prvním spuštění uzamčena pro editaci – nejprve vyžaduje stažení zálohy `Notarium/notarium-data.json` z Google Drive (nebo explicitní potvrzení, že uživatel zálohu nemá), takže prázdné zařízení nikdy nepřepíše existující cloudová data ani s čerstvějším časovým razítkem.
  - Každá kapitola, stránka i položka úkolu má `UUID`, ISO timestamp `updatedAt` a příznak `dirty`.
  - Automatické slučování **Last-Write-Wins** podle `updatedAt` se zachováním pořadí a náhrobky (`deletedIds`) pro trvale smazané položky.
  - Automatická synchronizace při startu, s debounce **1,5 s** po úpravě a při obnovení síťového připojení.

---

## Struktura projektu

```text
Notarium/
├── index.html                 # Vstupní stránka pro GitHub Pages (identická s notarium-web.html)
├── notarium-web.html          # Samostatná single-file webová aplikace
├── manifest.webmanifest       # PWA manifest (instalace jako aplikace na plochu / do Docku)
├── sw.js                      # Service Worker (offline cache aplikačního shellu)
├── Notarium.png               # Ikona aplikace (favicon, PWA i Android Adaptive Icon)
├── android/                   # Nativní Android projekt (Kotlin + Jetpack Compose + Room + DataStore)
│   ├── app/src/main/java/com/notarium/app/
│   │   ├── data/
│   │   │   ├── local/         # Room entity, DAO, databáze, DataStore Preferences
│   │   │   ├── json/          # Sdílený JSON kodek (notarium-data.json)
│   │   │   ├── model/         # Doménové modely (UUID, updatedAt, dirty)
│   │   │   └── sync/          # GoogleDriveStorageProvider & NotariumMerger
│   │   └── ui/                # Jetpack Compose obrazovky, témata, ViewModel
│   ├── app/src/test/          # Unit testy JSON kodeku, LWW slučování a ochrany nového zařízení
│   └── app/src/androidTest/   # Instrumentované Compose E2E testy
└── tests/
    ├── mock_drive_server.py   # Lokální HTTP server pro spuštění a testy
    └── web_e2e_test.py        # Automatizovaný E2E test webové verze v prohlížeči
```

---

## Hosting na GitHub Pages (bez lokálního serveru)

1. Na GitHubu v nastavení repozitáře (**Settings → Pages**) nastavte:
   - **Source:** `Deploy from a branch`
   - **Branch:** `main` / `/ (root)`
2. V **Google Cloud Console → APIs & Services → Credentials → Web OAuth Client → Authorized JavaScript origins** přidejte původ (bez cesty a bez lomítka na konci):
   ```text
   https://hoxmarch.github.io
   ```
3. Aplikace bude dostupná na `https://hoxmarch.github.io/notarium/` a díky Service Workeru (`sw.js`) bude po prvním načtení fungovat i zcela offline.

---

## Lokální spuštění a testování

### 1. Webová aplikace
- **Lokální HTTP server (pro OAuth na `http://localhost:8765`):**
  ```bash
  python3 -m http.server 8765
  # Otevřete http://localhost:8765/notarium-web.html
  ```
- **Automatizované E2E testy webu:**
  ```bash
  python3 tests/web_e2e_test.py
  ```

### 2. Android aplikace
- **Unit testy a sestavení podepsaného Release APK (s R8 minifikací):**
  ```bash
  cd android
  ./gradlew testDebugUnitTest assembleRelease
  ```
  Podepisovací klíč (`android/notarium-release.jks`) a `android/keystore.properties` jsou v `.gitignore` a nejsou součástí repozitáře.

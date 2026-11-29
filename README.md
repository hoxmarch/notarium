# Notarium

**Notarium** je minimalistický, offline-first poznámkový systém s **End-to-End šifrovanou synchronizací (E2EE)** do soukromého GitHub trezoru – bez Google OAuth a bez expirujících relací. Obě klientské aplikace sdílejí stejný datový i šifrovací formát (`notarium-vault.enc.json`) a vizuální identitu (*Cozy minimalismus*):

1. **Webová aplikace (GitHub Pages PWA):** Samostatný single-file HTML soubor [`index.html`](index.html) (identická kopie [`notarium-web.html`](notarium-web.html)) + PWA offline cache ([`manifest.webmanifest`](manifest.webmanifest), [`sw.js`](sw.js)).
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
- **End-to-End šifrovaná synchronizace (GitHub Vault E2EE) a ochrana nového zařízení:**
  - Data jsou před odesláním lokálně šifrována pomocí **AES-256-GCM** s odvozením klíče **PBKDF2-HMAC-SHA256** (`310 000` iterací) – na GitHub se ukládá pouze šifrovaný soubor `notarium-vault.enc.json` (cloud nikdy nevidí názvy kapitol ani obsah poznámek).
  - **Trvalé přihlášení:** GitHub Personal Access Token a šifrovací heslo se uloží lokálně – odpadá nutnost opakovaného přihlašování po zavření stránky.
  - **Ochrana nového zařízení:** Prázdná databáze na novém zařízení je po prvním spuštění uzamčena pro editaci – nejprve stáhne a rozšifruje zálohu z trezoru, takže prázdné zařízení nikdy nepřepíše existující cloudová data ani s čerstvějším časovým razítkem.
  - **Řešení konfliktů:** Last-Write-Wins podle ISO `updatedAt`, náhrobky (`deletedIds`) a atomická kontrola `sha` při zápisu na GitHub (při souběžném zápisu z více zařízení se automaticky provede re-pull + merge).

---

## Nastavení šifrovaného trezoru (GitHub Vault)

1. Na GitHubu vytvořte **soukromý (Private)** repozitář, např. `hoxmarch/vault-notarium`.
2. Vygenerujte **Fine-Grained Personal Access Token** (`https://github.com/settings/personal-access-tokens/new`):
   - **Repository access:** *Only select repositories* → `hoxmarch/vault-notarium`
   - **Repository permissions → Contents:** *Read and write*
3. Zvolte si silné **šifrovací heslo (passphrase)** a bezpečně si ho uložte (např. do správce hesel).
4. V aplikaci (na Webu i v Androidu) zadejte jednou repozitář (`hoxmarch/vault-notarium`), token a šifrovací heslo – přihlášení zůstane trvalé.

---

## Hosting na GitHub Pages

1. V nastavení repozitáře `hoxmarch/notarium` (**Settings → Pages**) nastavte **Deploy from a branch** → `main` / `/ (root)`.
2. Aplikace je dostupná na `https://hoxmarch.github.io/notarium/` a díky Service Workeru (`sw.js`) funguje po prvním načtení i plně offline (PWA).

---

## Testování a sestavení

### Webové E2E testy (včetně E2EE šifrování a GitHub trezoru)
```bash
python3 tests/web_e2e_test.py
```

### Android unit testy (včetně E2EE testů) a podepsaný Release APK
```bash
cd android
./gradlew testDebugUnitTest assembleRelease
```
Podepisovací klíč (`android/notarium-release.jks`) a `android/keystore.properties` jsou v `.gitignore` a nejsou součástí repozitáře.

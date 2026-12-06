#!/usr/bin/env python3
"""
Kompletní automatizovaný E2E test webové aplikace Notarium (notarium-web.html / index.html)
pomocí headless Chromium / Brave přes Chrome DevTools Protocol (bez externích závislostí).
"""
import base64
import json
import os
import shutil
import socket
import struct
import subprocess
import sys
import tempfile
import time
import urllib.request

ROOT_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
DATA_FILE = os.path.join(ROOT_DIR, "notarium-data.json")
SERVER_SCRIPT = os.path.join(os.path.dirname(__file__), "mock_drive_server.py")

BROWSER_CANDIDATES = [
    "/Applications/Brave Browser.app/Contents/MacOS/Brave Browser",
    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
    "/Applications/Chromium.app/Contents/MacOS/Chromium",
]


def find_browser():
    for path in BROWSER_CANDIDATES:
        if os.path.exists(path):
            return path
    raise RuntimeError("Nebyl nalezen Chromium/Chrome/Brave prohlížeč.")


class SimpleCDPClient:
    """Minimalistický RFC 6455 WebSocket klient pro Chrome DevTools Protocol."""

    def __init__(self, ws_url: str):
        assert ws_url.startswith("ws://")
        rest = ws_url[5:]
        host_port, path = rest.split("/", 1)
        path = "/" + path
        host, port = host_port.split(":")
        self.sock = socket.create_connection((host, int(port)), timeout=15)
        self.sock.settimeout(15)
        key = base64.b64encode(os.urandom(16)).decode("ascii")
        handshake = (
            f"GET {path} HTTP/1.1\r\n"
            f"Host: {host_port}\r\n"
            f"Upgrade: websocket\r\n"
            f"Connection: Upgrade\r\n"
            f"Sec-WebSocket-Key: {key}\r\n"
            f"Sec-WebSocket-Version: 13\r\n\r\n"
        )
        self.sock.sendall(handshake.encode("ascii"))
        resp = b""
        while b"\r\n\r\n" not in resp:
            chunk = self.sock.recv(4096)
            if not chunk:
                raise RuntimeError("WebSocket handshake selhal")
            resp += chunk
        header_end = resp.index(b"\r\n\r\n") + 4
        self._buf = resp[header_end:]
        self._msg_id = 0

    def _recv_exact(self, n: int) -> bytes:
        while len(self._buf) < n:
            chunk = self.sock.recv(65536)
            if not chunk:
                raise EOFError("WebSocket uzavřen")
            self._buf += chunk
        out = self._buf[:n]
        self._buf = self._buf[n:]
        return out

    def _read_frame(self):
        while True:
            b1, b2 = self._recv_exact(2)
            opcode = b1 & 0x0F
            masked = (b2 & 0x80) != 0
            length = b2 & 0x7F
            if length == 126:
                length = struct.unpack("!H", self._recv_exact(2))[0]
            elif length == 127:
                length = struct.unpack("!Q", self._recv_exact(8))[0]
            mask = self._recv_exact(4) if masked else b""
            payload = self._recv_exact(length)
            if masked:
                payload = bytes(b ^ mask[i % 4] for i, b in enumerate(payload))
            if opcode == 0x8:
                raise EOFError("WebSocket close")
            if opcode == 0x9:  # ping -> pong
                self._send_raw(0xA, payload)
                continue
            if opcode == 0x1:
                return payload.decode("utf-8")

    def _send_raw(self, opcode: int, data: bytes):
        mask = os.urandom(4)
        header = bytearray([0x80 | opcode])
        n = len(data)
        if n < 126:
            header.append(0x80 | n)
        elif n < 65536:
            header.append(0x80 | 126)
            header.extend(struct.pack("!H", n))
        else:
            header.append(0x80 | 127)
            header.extend(struct.pack("!Q", n))
        header.extend(mask)
        masked = bytes(b ^ mask[i % 4] for i, b in enumerate(data))
        self.sock.sendall(bytes(header) + masked)

    def send(self, method: str, params=None):
        self._msg_id += 1
        req_id = self._msg_id
        msg = {"id": req_id, "method": method}
        if params is not None:
            msg["params"] = params
        self._send_raw(0x1, json.dumps(msg).encode("utf-8"))
        while True:
            raw = self._read_frame()
            obj = json.loads(raw)
            if obj.get("id") == req_id:
                if "error" in obj:
                    raise RuntimeError(f"CDP error on {method}: {obj['error']}")
                return obj.get("result", {})

    def eval_js(self, expr: str):
        res = self.send(
            "Runtime.evaluate",
            {"expression": f"(async () => {{ {expr} }})()", "awaitPromise": True, "returnByValue": True},
        )
        if "exceptionDetails" in res:
            raise RuntimeError(f"JS exception: {res['exceptionDetails']}")
        return res.get("result", {}).get("value")

    def close(self):
        try:
            self.sock.close()
        except Exception:
            pass


def wait_for(fn, timeout=8.0, interval=0.15, msg="Podmínka nebyla splněna"):
    deadline = time.time() + timeout
    last_val = None
    while time.time() < deadline:
        last_val = fn()
        if last_val:
            return last_val
        time.sleep(interval)
    raise AssertionError(f"{msg} (poslední hodnota: {last_val!r})")


def run_tests():
    if os.path.exists(DATA_FILE):
        os.remove(DATA_FILE)

    port = 8766
    debug_port = 9229
    user_data_dir = tempfile.mkdtemp(prefix="notarium_chrome_")
    import_fixture_path = os.path.join(user_data_dir, "import-fixture.json")

    server_proc = subprocess.Popen(
        [sys.executable, SERVER_SCRIPT, "--port", str(port)],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
    )
    browser_proc = None
    cdp = None

    try:
        # Počkat na HTTP server a ověřit soubory pro GitHub Pages / PWA
        wait_for(
            lambda: _http_ok(f"http://127.0.0.1:{port}/index.html"),
            timeout=6.0,
            msg="HTTP server nenastartoval",
        )
        assert _http_ok(f"http://127.0.0.1:{port}/notarium-web.html"), "notarium-web.html nedostupné"
        assert _http_ok(f"http://127.0.0.1:{port}/manifest.webmanifest"), "manifest.webmanifest nedostupné"
        assert _http_ok(f"http://127.0.0.1:{port}/sw.js"), "sw.js nedostupné"

        with open(os.path.join(ROOT_DIR, "index.html"), "rb") as f1, open(os.path.join(ROOT_DIR, "notarium-web.html"), "rb") as f2:
            assert f1.read() == f2.read(), "index.html a notarium-web.html se rozcházejí!"

        browser_bin = find_browser()
        browser_proc = subprocess.Popen(
            [
                browser_bin,
                "--headless=new",
                f"--remote-debugging-port={debug_port}",
                f"--user-data-dir={user_data_dir}",
                "--window-size=1440,900",
                "--no-first-run",
                "--no-default-browser-check",
                "about:blank",
            ],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )

        def get_ws_url():
            try:
                with urllib.request.urlopen(f"http://127.0.0.1:{debug_port}/json/list", timeout=2) as r:
                    tabs = json.loads(r.read().decode("utf-8"))
                    for t in tabs:
                        if t.get("type") == "page" and t.get("webSocketDebuggerUrl"):
                            return t["webSocketDebuggerUrl"]
            except Exception:
                return None

        ws_url = wait_for(get_ws_url, timeout=10.0, msg="Nepodařilo se připojit k CDP prohlížeče")
        cdp = SimpleCDPClient(ws_url)
        cdp.send("Page.enable")
        cdp.send("Runtime.enable")
        cdp.send("Network.enable")
        cdp.send("DOM.enable")

        # 1. Start aplikace na novém zařízení -> Cloud-first zámek, favicon, rychlost
        t0 = time.time()
        cdp.send("Page.navigate", {"url": f"http://127.0.0.1:{port}/index.html"})
        wait_for(
            lambda: cdp.eval_js("return Boolean(window.__NOTARIUM__ && document.getElementById('cloudSetupGate'));"),
            timeout=5.0,
            msg="Aplikace Notarium se nenačetla",
        )
        load_ms = int((time.time() - t0) * 1000)
        assert load_ms < 2500, f"Start příliš pomalý: {load_ms}ms"

        gate_visible = cdp.eval_js("return !document.getElementById('cloudSetupGate').classList.contains('hidden');")
        is_locked = cdp.eval_js("return window.__NOTARIUM__.isEditingLocked();")
        add_chap_disabled = cdp.eval_js("return document.getElementById('addChapterBtn').disabled;")
        add_page_disabled = cdp.eval_js("return document.getElementById('addPageBtn').disabled;")
        assert gate_visible and is_locked, "Nové zařízení s prázdnou DB musí zobrazit cloud-first zámek"
        assert add_chap_disabled and add_page_disabled, "Přidávání kapitol a stránek musí být při zámku zakázané"

        # Ověřit, že prázdná DB ani s čerstvějším časovým razítkem nikdy nepřepíše starší cloudovou zálohu
        merge_ok = cdp.eval_js("""
            const emptyNewerLocal = {
                ...window.__NOTARIUM__.createEmptyData(),
                updatedAt: '2099-01-01T00:00:00.000Z',
                theme: 'default'
            };
            const olderCloud = {
                schemaVersion: 1,
                updatedAt: '2025-06-01T10:00:00.000Z',
                theme: 'cocoa',
                chapters: [{
                    id: 'cloud-chap-1',
                    title: 'Cloudová kapitola',
                    order: 0,
                    updatedAt: '2025-06-01T10:00:00.000Z',
                    dirty: false,
                    pages: [{
                        id: 'cloud-page-1',
                        title: 'Cloudová poznámka',
                        type: 'text',
                        content: 'Důležitý text ze zálohy',
                        todos: [],
                        order: 0,
                        updatedAt: '2025-06-01T10:00:00.000Z',
                        dirty: false
                    }]
                }],
                archivedChapters: [],
                archivedPages: [],
                trashedChapters: [],
                trashedPages: [],
                deletedIds: []
            };
            const merged = window.__NOTARIUM__.mergeNotariumData(emptyNewerLocal, olderCloud);
            return merged.chapters.length === 1
                && merged.chapters[0].title === 'Cloudová kapitola'
                && merged.chapters[0].pages[0].content === 'Důležitý text ze zálohy'
                && merged.theme === 'cocoa';
        """)
        assert merge_ok, "Prázdná lokální DB přepsala starší cloudovou zálohu!"

        icon_href = cdp.eval_js("return document.querySelector('link[rel=icon]').href;")
        assert icon_href.startswith("data:image/png;base64,"), "Favicon není PNG data URI z Notarium.png"

        # Ověřit viditelné verzování a ochranu proti autofill / password manageru (0 input[type=password])
        version_text = cdp.eval_js("return document.getElementById('appVersionBadge')?.textContent?.trim();")
        assert version_text == "v1.1.0" and cdp.eval_js("return window.__NOTARIUM__.version;") == "1.1.0", f"Chybí viditelná verze v1.1.0: {version_text}"
        pwd_inputs = cdp.eval_js("return document.querySelectorAll('input[type=\"password\"]').length;")
        assert pwd_inputs == 0, f"V DOM nesmí být žádný input[type=password], nalezeno: {pwd_inputs}"
        autofill_ok = cdp.eval_js("""
            const ids = ['pageTitleInput', 'plainTextEditor', 'newTodoInput', 'newChapterInput'];
            return ids.every(id => {
                const el = document.getElementById(id);
                return el && el.getAttribute('autocomplete') === 'off' && el.getAttribute('data-lpignore') === 'true';
            });
        """)
        assert autofill_ok, "Chybí anti-autofill atributy na editačních polích!"
        print(f"[PASS] 1. Start aplikace ({load_ms} ms), verze {version_text}, anti-autofill (0 password inputů), PWA a cloud-first zámek")

        # Odemknout lokální start bez zálohy (uživatelské potvrzení)
        cdp.eval_js("""
            document.getElementById('gateStartLocalBtn').click();
            document.getElementById('confirmOkBtn').click();
        """)
        wait_for(
            lambda: cdp.eval_js("return !window.__NOTARIUM__.isEditingLocked() && !document.getElementById('addChapterBtn').disabled;"),
            msg="Odemčení prázdné databáze selhalo",
        )

        # 2. Vytvoření 2 kapitol, přejmenování a změna pořadí kapitol
        cdp.eval_js("""
            document.getElementById('addChapterBtn').click();
            const inp = document.getElementById('newChapterInput');
            inp.value = 'Projekt Alfa';
            inp.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        """)
        wait_for(lambda: cdp.eval_js("return document.getElementById('breadcrumbChapter').textContent === 'Projekt Alfa';"), msg="První kapitola nebyla vytvořena")

        cdp.eval_js("""
            document.getElementById('addChapterBtn').click();
            const inp = document.getElementById('newChapterInput');
            inp.value = 'E2E Kapitola';
            inp.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        """)
        wait_for(lambda: cdp.eval_js("return document.getElementById('breadcrumbChapter').textContent === 'E2E Kapitola';"), msg="Druhá kapitola nebyla vytvořena")

        # Přejmenování kapitoly
        cdp.eval_js("""
            const items = Array.from(document.querySelectorAll('#chapterList .chapter-item'));
            const target = items.find(el => el.textContent.includes('E2E Kapitola'));
            target.querySelector('[data-action="rename-chapter"]').click();
        """)
        cdp.eval_js("""
            const rInp = document.querySelector('[data-testid="rename-chapter-input"]');
            rInp.value = 'E2E Přejmenovaná';
            rInp.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        """)
        wait_for(lambda: cdp.eval_js("return document.getElementById('breadcrumbChapter').textContent === 'E2E Přejmenovaná';"), msg="Kapitola nebyla přejmenována")

        # Změna pořadí kapitoly nahoru
        before_order = cdp.eval_js("return Array.from(document.querySelectorAll('#chapterList .chapter-title-text')).map(x => x.textContent);")
        cdp.eval_js("""
            const items = Array.from(document.querySelectorAll('#chapterList .chapter-item'));
            items[items.length - 1].querySelector('[data-action="move-chapter-up"]').click();
        """)
        after_order = cdp.eval_js("return Array.from(document.querySelectorAll('#chapterList .chapter-title-text')).map(x => x.textContent);")
        assert before_order == ["Projekt Alfa", "E2E Přejmenovaná"] and after_order == ["E2E Přejmenovaná", "Projekt Alfa"], f"Řazení kapitol selhalo: {before_order} -> {after_order}"
        print(f"[PASS] 2. Vytvoření, přejmenování a změna pořadí kapitol: {after_order}")

        # 3. Vytvoření stránky, přejmenování, řazení stránek, psaní textu, přepnutí na To-Do
        cdp.eval_js("document.getElementById('addPageBtn').click();")
        cdp.eval_js("""
            const title = document.getElementById('pageTitleInput');
            title.value = 'E2E Poznámka';
            title.dispatchEvent(new Event('input', { bubbles: true }));
            const ta = document.getElementById('plainTextEditor');
            ta.value = 'Koupit kávu\\nNapsat testy';
            ta.dispatchEvent(new Event('input', { bubbles: true }));
        """)
        pages_before = cdp.eval_js("return Array.from(document.querySelectorAll('#pageList .page-card-title')).map(x => x.textContent.trim());")
        assert pages_before[0] == "E2E Poznámka" and len(pages_before) == 2
        cdp.eval_js("document.querySelectorAll('#pageList .page-card')[0].querySelector('[data-action=\"move-down\"]').click();")
        pages_after = cdp.eval_js("return Array.from(document.querySelectorAll('#pageList .page-card-title')).map(x => x.textContent.trim());")
        assert pages_after[1] == "E2E Poznámka", f"Řazení stránek selhalo: {pages_after}"

        # Pin up: připnout 'E2E Poznámka' -> přesune se na index 0 s příznakem .pinned; nová stránka se vloží až na index 1
        cdp.eval_js("document.getElementById('pinPageBtn').click();")
        pinned_order = cdp.eval_js("return Array.from(document.querySelectorAll('#pageList .page-card')).map(c => ({ title: c.querySelector('.page-card-title').textContent.trim(), pinned: c.classList.contains('pinned') }));")
        assert pinned_order[0]["title"] == "E2E Poznámka" and pinned_order[0]["pinned"] is True, f"Pin up selhal: {pinned_order}"
        assert pinned_order[1]["pinned"] is False, f"V kapitole smí být připnutá jen 1 poznámka: {pinned_order}"
        # Odepnout zpět, aby navazující testy pokračovaly s očekávaným stavem
        cdp.eval_js("document.getElementById('pinPageBtn').click();")
        unpinned_check = cdp.eval_js("return document.querySelectorAll('#pageList .page-card.pinned').length;")
        assert unpinned_check == 0, "Odepnutí poznámky selhalo"

        cdp.eval_js("document.getElementById('modeTodoBtn').click();")
        todo_count_1 = cdp.eval_js("return document.querySelectorAll('#todoItemsList .todo-row').length;")
        assert todo_count_1 == 2, f"Konverze textu na To-Do selhala: {todo_count_1}"
        cdp.eval_js("""
            const inp = document.getElementById('newTodoInput');
            inp.value = 'Ověřit synchronizaci';
            inp.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        """)
        todo_count_2 = cdp.eval_js("return document.querySelectorAll('#todoItemsList .todo-row').length;")
        assert todo_count_2 == 3, f"Přidání To-Do Enterem selhalo: {todo_count_2}"
        cdp.eval_js("document.querySelectorAll('#todoItemsList .todo-checkbox')[2].click();")
        is_checked = cdp.eval_js("return document.querySelectorAll('#todoItemsList .todo-checkbox')[2].classList.contains('checked');")
        assert is_checked, "Odškrtnutí To-Do položky selhalo"

        # Ověřit anti-autofill na To-Do položkách a přesun položek nahoru / dolů
        todo_autofill_ok = cdp.eval_js("""
            const inputs = Array.from(document.querySelectorAll('#todoItemsList .todo-text-input'));
            return inputs.length === 3 && inputs.every(el => el.getAttribute('autocomplete') === 'off' && el.getAttribute('data-lpignore') === 'true');
        """)
        assert todo_autofill_ok, "To-Do textová pole nemají anti-autofill atributy"
        cdp.eval_js("document.querySelectorAll('#todoItemsList .todo-row')[2].querySelector('[data-action=\"move-todo-up\"]').click();")
        todo_after_up = cdp.eval_js("return Array.from(document.querySelectorAll('#todoItemsList .todo-text-input')).map(i => i.value);")
        assert todo_after_up == ["Koupit kávu", "Ověřit synchronizaci", "Napsat testy"], f"Přesun To-Do nahoru selhal: {todo_after_up}"
        cdp.eval_js("document.querySelectorAll('#todoItemsList .todo-row')[0].querySelector('[data-action=\"move-todo-down\"]').click();")
        todo_after_down = cdp.eval_js("return Array.from(document.querySelectorAll('#todoItemsList .todo-text-input')).map(i => i.value);")
        assert todo_after_down == ["Ověřit synchronizaci", "Koupit kávu", "Napsat testy"], f"Přesun To-Do dolů selhal: {todo_after_down}"
        print("[PASS] 3. Stránky: vytvoření, řazení, Pin up, čistý text -> To-Do, přidání Enterem, odškrtnutí a přesun To-Do ↑/↓")

        # 4. Zkopírovat stránku do jiné kapitoly (Projekt Alfa)
        cdp.eval_js("document.getElementById('copyPageBtn').click();")
        cdp.eval_js("""
            const sel = document.getElementById('copyTargetChapterSelect');
            const opt = Array.from(sel.options).find(o => o.textContent.includes('Projekt Alfa'));
            sel.value = opt.value;
            document.getElementById('copyConfirmBtn').click();
        """)
        wait_for(
            lambda: cdp.eval_js("return document.getElementById('breadcrumbChapter').textContent === 'Projekt Alfa' && document.getElementById('breadcrumbPage').textContent === 'E2E Poznámka (kopie)';"),
            msg="Kopírování stránky do jiné kapitoly selhalo",
        )
        print("[PASS] 4. Zkopírování stránky do jiné kapitoly (Projekt Alfa > E2E Poznámka (kopie))")

        # 5. Archiv, Koš, Obnovení, Trvalé smazání, Vysypat koš
        cdp.eval_js("document.getElementById('archivePageBtn').click();")
        cdp.eval_js("document.getElementById('navArchiveBtn').click();")
        arch_text = cdp.eval_js("return document.getElementById('archiveList').textContent;")
        assert "E2E Poznámka (kopie)" in arch_text, "Stránka se neobjevila v Archivu"
        cdp.eval_js("""
            const card = Array.from(document.querySelectorAll('#archiveList .item-card')).find(c => c.textContent.includes('E2E Poznámka (kopie)'));
            card.querySelector('[data-action="restore-page"]').click();
        """)
        wait_for(lambda: cdp.eval_js("return document.getElementById('breadcrumbPage').textContent === 'E2E Poznámka (kopie)';"), msg="Obnovení z archivu selhalo")

        cdp.eval_js("document.getElementById('trashPageBtn').click();")
        cdp.eval_js("document.getElementById('navTrashBtn').click();")
        trash_text = cdp.eval_js("return document.getElementById('trashList').textContent;")
        assert "E2E Poznámka (kopie)" in trash_text, "Stránka se neobjevila v Koši"
        cdp.eval_js("""
            const card = Array.from(document.querySelectorAll('#trashList .item-card')).find(c => c.textContent.includes('E2E Poznámka (kopie)'));
            card.querySelector('[data-action="restore-page"]').click();
        """)
        wait_for(lambda: cdp.eval_js("return document.getElementById('breadcrumbPage').textContent === 'E2E Poznámka (kopie)';"), msg="Vrácení z koše selhalo")

        cdp.eval_js("document.getElementById('trashPageBtn').click();")
        cdp.eval_js("document.getElementById('navTrashBtn').click();")
        cdp.eval_js("""
            const card = Array.from(document.querySelectorAll('#trashList .item-card')).find(c => c.textContent.includes('E2E Poznámka (kopie)'));
            card.querySelector('[data-action="delete-page"]').click();
            document.getElementById('confirmOkBtn').click();
        """)
        trash_after_del = cdp.eval_js("return document.getElementById('trashList').textContent;")
        assert "E2E Poznámka (kopie)" not in trash_after_del, "Trvalé smazání položky selhalo"

        # Přesunout stránku do koše a ověřit Vysypat koš
        cdp.eval_js("document.querySelector('#chapterList .chapter-item').click();")
        cdp.eval_js("document.getElementById('trashPageBtn').click();")
        cdp.eval_js("document.getElementById('navTrashBtn').click();")
        cdp.eval_js("document.getElementById('emptyTrashBtn').click(); document.getElementById('confirmOkBtn').click();")
        trash_empty = cdp.eval_js("return document.getElementById('trashList').textContent;")
        assert "Koš je prázdný" in trash_empty, f"Vysypání koše selhalo: {trash_empty}"
        print("[PASS] 5. Archiv, Koš, Vrátit poznámku, Smazat poznámku i Vysypat koš")

        # 6. Přepínání všech 8 barevných témat přes ComboBox + verze v Nastavení + Export/Import JSON
        cdp.eval_js("document.getElementById('navSettingsBtn').click();")
        settings_ver = cdp.eval_js("return document.getElementById('settingsVersionLabel')?.textContent || '';")
        assert "v1.1.0" in settings_ver, f"V Nastavení chybí verze v1.1.0: {settings_ver}"
        for theme_name in ("sage", "peach", "cocoa", "ocean", "lavender", "midnight", "emerald", "default"):
            cdp.eval_js(f"""
                const sel = document.getElementById('themeSelect');
                sel.value = {json.dumps(theme_name)};
                sel.dispatchEvent(new Event('change', {{ bubbles: true }}));
            """)
            attr = cdp.eval_js("return document.documentElement.getAttribute('data-theme') || 'default';")
            assert attr == theme_name, f"Téma {theme_name} nebylo aplikováno přes ComboBox: {attr}"
        cdp.eval_js("""
            const sel = document.getElementById('themeSelect');
            sel.value = 'ocean';
            sel.dispatchEvent(new Event('change', { bubbles: true }));
        """)

        cdp.eval_js("document.getElementById('exportJsonBtn').click();")
        exp_fb = cdp.eval_js("return document.getElementById('exportFeedback').textContent;")
        assert "úspěšně stažena" in exp_fb, f"Export feedback chybí: {exp_fb}"

        fixture = {
            "schemaVersion": 1,
            "updatedAt": "2026-11-28T17:00:00.000Z",
            "theme": "peach",
            "chapters": [
                {
                    "id": "11111111-1111-4111-8111-111111111111",
                    "title": "Importovaná kapitola",
                    "order": 0,
                    "updatedAt": "2026-11-28T17:00:00.000Z",
                    "dirty": False,
                    "pages": [
                        {
                            "id": "22222222-2222-4222-8222-222222222222",
                            "title": "Importovaná stránka",
                            "type": "text",
                            "content": "Obsah ze zálohy JSON.",
                            "todos": [],
                            "order": 0,
                            "updatedAt": "2026-11-28T17:00:00.000Z",
                            "dirty": False,
                        }
                    ],
                }
            ],
            "archivedChapters": [],
            "archivedPages": [],
            "trashedChapters": [],
            "trashedPages": [],
            "deletedIds": [],
        }
        with open(import_fixture_path, "w", encoding="utf-8") as f:
            json.dump(fixture, f, ensure_ascii=False, indent=2)

        doc = cdp.send("DOM.getDocument")
        inp_node = cdp.send("DOM.querySelector", {"nodeId": doc["root"]["nodeId"], "selector": "#importJsonInput"})
        cdp.send("DOM.setFileInputFiles", {"nodeId": inp_node["nodeId"], "files": [import_fixture_path]})
        wait_for(
            lambda: cdp.eval_js("return document.getElementById('importFeedback').textContent.includes('úspěšně importována');"),
            msg="Import JSON selhal",
        )
        imported_chap = cdp.eval_js("return document.getElementById('chapterList').textContent;")
        assert "Importovaná kapitola" in imported_chap, "Importovaná kapitola se nezobrazila"
        assert cdp.eval_js("return document.documentElement.getAttribute('data-theme');") == "peach"
        print("[PASS] 6. Přepínání všech 8 barevných témat přes ComboBox, verze v Nastavení a Export / Import JSON")

        # 7. Ověření absence Resetu / Mock Drive / Google Drive, přítomnosti GitHub Vault E2EE a offline perzistence (IndexedDB)
        assert cdp.eval_js("return document.getElementById('resetDemoBtn') === null;"), "Tlačítko Reset nebylo odstraněno"
        assert cdp.eval_js("return document.getElementById('syncProviderSelect') === null;"), "Přepínač Mock Drive nebyl odstraněn"
        assert cdp.eval_js("return document.getElementById('gdriveAuthBtn') === null;"), "Google Drive OAuth nebylo odstraněno"
        assert cdp.eval_js("return document.getElementById('vaultSaveConnectBtn') !== null;"), "Tlačítko GitHub trezoru chybí"

        cdp.send("Network.emulateNetworkConditions", {
            "offline": True,
            "latency": 0,
            "downloadThroughput": 0,
            "uploadThroughput": 0,
        })
        cdp.eval_js("window.dispatchEvent(new Event('offline'));")
        wait_for(
            lambda: cdp.eval_js("return document.getElementById('statusText').textContent === 'Offline';"),
            timeout=4.0,
            msg="Hlavička nepřešla do stavu Offline",
        )

        cdp.eval_js("""
            document.getElementById('addChapterBtn').click();
            const inp = document.getElementById('newChapterInput');
            inp.value = 'Offline IndexedDB Kapitola';
            inp.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        """)
        wait_for(lambda: cdp.eval_js("return document.getElementById('breadcrumbChapter').textContent === 'Offline IndexedDB Kapitola';"), msg="Offline kapitola nebyla vytvořena")
        cdp.eval_js("""
            const ta = document.getElementById('plainTextEditor');
            ta.value = 'Poznámka uložená lokálně v offline režimu.';
            ta.dispatchEvent(new Event('input', { bubbles: true }));
        """)
        time.sleep(0.5)

        cdp.send("Network.emulateNetworkConditions", {
            "offline": False,
            "latency": 0,
            "downloadThroughput": -1,
            "uploadThroughput": -1,
        })
        cdp.send("Page.reload", {"ignoreCache": True})
        wait_for(
            lambda: cdp.eval_js("return Boolean(window.__NOTARIUM__ && document.getElementById('chapterList').textContent.includes('Offline IndexedDB Kapitola'));"),
            timeout=5.0,
            msg="Offline změna se neobnovila z IndexedDB po reloadu",
        )
        print("[PASS] 7. Bez Google Drive / Mock Drive / Reset a offline perzistence v IndexedDB ověřena")

        # Připnout poznámku v Offline IndexedDB Kapitole a ověřit, že Pin up přežije E2EE sync i obnovu na novém zařízení
        cdp.eval_js("document.getElementById('pinPageBtn').click();")
        assert cdp.eval_js("return document.querySelectorAll('#pageList .page-card.pinned').length === 1;"), "Pin up před E2EE syncem selhal"

        # 8. E2EE GitHub trezor: šifrovaný upload, kontrola absence plaintextu na serveru, trvalé přihlášení a obnova na novém zařízení
        api_base = f"http://127.0.0.1:{port}/mock-github"
        mock_token = "test_github_pat_notarium_123"
        passphrase = "TajnéHesloPřílišŽluťoučký2026!"

        cdp.eval_js(f"""
            window.__NOTARIUM__.setVaultApiBase({json.dumps(api_base)});
            document.getElementById('navSettingsBtn').click();
            document.getElementById('vaultRepoInput').value = 'hoxmarch/vault-notarium';
            document.getElementById('vaultTokenInput').value = {json.dumps(mock_token)};
            document.getElementById('vaultPassphraseInput').value = {json.dumps(passphrase)};
            document.getElementById('vaultSaveConnectBtn').click();
        """)
        wait_for(
            lambda: cdp.eval_js("return document.getElementById('statusText').textContent === 'Uloženo v trezoru (E2EE)';"),
            timeout=8.0,
            msg="Šifrovaná synchronizace do GitHub trezoru selhala",
        )

        # Ověřit přímo na serveru, že uložený soubor je zašifrovaný AES-256-GCM a neobsahuje plaintext
        req = urllib.request.Request(
            f"{api_base}/repos/hoxmarch/vault-notarium/contents/notarium-vault.enc.json",
            headers={"Authorization": f"Bearer {mock_token}"},
        )
        with urllib.request.urlopen(req, timeout=4) as r:
            gh_meta = json.loads(r.read().decode("utf-8"))
        envelope_raw = base64.b64decode(gh_meta["content"]).decode("utf-8")
        envelope_obj = json.loads(envelope_raw)
        assert envelope_obj["v"] == 1 and envelope_obj["alg"] == "AES-256-GCM" and envelope_obj["kdf"] == "PBKDF2-SHA256"
        assert "Offline IndexedDB Kapitola" not in envelope_raw, "Server obdržel nešifrovaný plaintext!"
        assert "Poznámka uložená lokálně" not in envelope_raw, "Server obdržel nešifrovaný obsah!"

        # Ověřit trvalé přihlášení po reloadu (localStorage)
        cdp.send("Page.reload", {"ignoreCache": True})
        wait_for(
            lambda: cdp.eval_js("return Boolean(window.__NOTARIUM__ && document.getElementById('vaultAccountLabel').textContent.includes('Připojeno trvale'));"),
            timeout=5.0,
            msg="Trvalé přihlášení nepřežilo reload stránky",
        )

        # Simulace nového zařízení (smazání localStorage + IndexedDB) -> špatné heslo musí zůstat zamčené -> správné heslo rozšifruje a obnoví
        cdp.eval_js("""
            localStorage.clear();
            await new Promise((res) => {
                const del = indexedDB.deleteDatabase('NotariumDB');
                del.onsuccess = del.onerror = del.onblocked = () => res();
            });
        """)
        cdp.send("Page.reload", {"ignoreCache": True})
        wait_for(
            lambda: cdp.eval_js("return Boolean(window.__NOTARIUM__ && window.__NOTARIUM__.isEditingLocked());"),
            timeout=5.0,
            msg="Nové zařízení se nezamklo na cloud-first obrazovce",
        )

        # Pokus se špatným heslem -> musí selhat a neodemknout editaci
        cdp.eval_js(f"""
            window.__NOTARIUM__.setVaultApiBase({json.dumps(api_base)});
            document.getElementById('gateRepoInput').value = 'hoxmarch/vault-notarium';
            document.getElementById('gateTokenInput').value = {json.dumps(mock_token)};
            document.getElementById('gatePassphraseInput').value = 'SpatneHeslo999';
            document.getElementById('gateConnectVaultBtn').click();
        """)
        wait_for(
            lambda: cdp.eval_js("return document.getElementById('gateFeedback').textContent.includes('rozšifrovat');"),
            timeout=8.0,
            msg="Špatné šifrovací heslo nebylo odmítnuto",
        )
        assert cdp.eval_js("return window.__NOTARIUM__.isEditingLocked();"), "Po chybném hesle se editace nesmí odemknout!"

        # Pokus se správným heslem -> stáhne, rozšifruje, odemkne a obnoví poznámky
        cdp.eval_js(f"""
            document.getElementById('gatePassphraseInput').value = {json.dumps(passphrase)};
            document.getElementById('gateConnectVaultBtn').click();
        """)
        wait_for(
            lambda: cdp.eval_js("return !window.__NOTARIUM__.isEditingLocked() && document.getElementById('chapterList').textContent.includes('Offline IndexedDB Kapitola');"),
            timeout=8.0,
            msg="Stažené a rozšifrované poznámky se neobnovily na novém zařízení",
        )
        restored_pin_ok = cdp.eval_js("""
            const chaps = window.__NOTARIUM__.getState().chapters;
            const c = chaps.find(x => x.title === 'Offline IndexedDB Kapitola');
            return Boolean(c && c.pages[0] && c.pages[0].pinned === true);
        """)
        assert restored_pin_ok, "Připnutá poznámka (Pin up) se nesynchronizovala přes E2EE trezor!"
        print("[PASS] 8. E2EE GitHub trezor (AES-256-GCM), Pin up sync, trvalé přihlášení, odmítnutí chybného hesla a obnova")

        # 9. Bullet-proof sync: editace poznámky BĚHEM probíhající synchronizace (GET i PUT) + ochrana konfliktu bez ztráty dat
        # 9a) Unit ověření dirty-local vs novější remote -> lokální dirty vyhraje a serverová verze se uloží jako konfliktní kopie
        conflict_ok = cdp.eval_js("""
            const localDirty = {
                schemaVersion: 1,
                updatedAt: '2026-12-01T10:00:00.000Z',
                theme: 'ocean',
                themeDirty: true,
                chapters: [{
                    id: 'chap-c',
                    title: 'Konfliktní kapitola',
                    order: 0,
                    updatedAt: '2026-12-01T10:00:00.000Z',
                    dirty: true,
                    pages: [{
                        id: 'page-c',
                        title: 'Poznámka',
                        type: 'text',
                        content: 'Moje lokální rozpracované změny',
                        todos: [],
                        order: 0,
                        pinned: false,
                        updatedAt: '2026-12-01T10:00:00.000Z',
                        dirty: true
                    }]
                }],
                archivedChapters: [], archivedPages: [], trashedChapters: [], trashedPages: [], deletedIds: []
            };
            const newerRemote = {
                schemaVersion: 1,
                updatedAt: '2026-12-01T12:00:00.000Z',
                theme: 'cocoa',
                chapters: [{
                    id: 'chap-c',
                    title: 'Konfliktní kapitola',
                    order: 0,
                    updatedAt: '2026-12-01T12:00:00.000Z',
                    dirty: false,
                    pages: [{
                        id: 'page-c',
                        title: 'Poznámka',
                        type: 'text',
                        content: 'Novější změna z druhého zařízení',
                        todos: [],
                        order: 0,
                        pinned: false,
                        updatedAt: '2026-12-01T12:00:00.000Z',
                        dirty: false
                    }]
                }],
                archivedChapters: [], archivedPages: [], trashedChapters: [], trashedPages: [], deletedIds: []
            };
            const merged = window.__NOTARIUM__.mergeNotariumData(localDirty, newerRemote);
            const pages = merged.chapters[0].pages;
            const mainPage = pages.find(p => p.id === 'page-c');
            const conflictCopy = pages.find(p => p.title.includes('(konflikt ze serveru)'));
            return merged.theme === 'ocean'
                && mainPage?.content === 'Moje lokální rozpracované změny'
                && conflictCopy?.content === 'Novější změna z druhého zařízení';
        """)
        assert conflict_ok, "Dirty-local ochrana s konfliktní kopií ze serveru selhala!"

        # 9b) Živý race-condition test: editace během zpožděného GET (readRemote) i během zpožděného PUT (writeRemote)
        cdp.eval_js("""
            const origFetch = window.fetch.bind(window);
            window.__syncFetchLog = [];
            window.fetch = async (url, opts) => {
                const method = (opts?.method || 'GET').toUpperCase();
                window.__syncFetchLog.push(method);
                if (window.__syncFetchLog.length <= 2) {
                    await new Promise(r => setTimeout(r, 450));
                }
                return origFetch(url, opts);
            };
            // Otevřít první kapitolu a poznámku
            document.querySelector('#chapterList .chapter-item').click();
            // Spustit synchronizaci na pozadí (nebude dokončena dříve než za ~900 ms)
            window.__midSyncPromise = window.__NOTARIUM__.performSync();
        """)
        time.sleep(0.15)
        # Edit během GET (readRemote)
        cdp.eval_js("""
            const ta = document.getElementById('plainTextEditor');
            ta.focus();
            ta.value = 'Text napsaný během GET synchronizace';
            ta.dispatchEvent(new Event('input', { bubbles: true }));
        """)
        time.sleep(0.50)
        # Edit během PUT (writeRemote)
        cdp.eval_js("""
            const ta = document.getElementById('plainTextEditor');
            ta.focus();
            ta.value = 'Text napsaný během GET synchronizace + dodatek během PUT!';
            ta.dispatchEvent(new Event('input', { bubbles: true }));
        """)
        # Počkat na dokončení úvodního syncu i automatického navazujícího syncu
        wait_for(
            lambda: cdp.eval_js("return window.__NOTARIUM__.getSyncStatus() === 'synced' && !window.__NOTARIUM__.hasDirtyChanges();"),
            timeout=10.0,
            msg="Navazující synchronizace po úpravách během syncu se nedokončila",
        )
        surviving_text = cdp.eval_js("""
            const st = window.__NOTARIUM__.getState();
            const c = st.chapters.find(x => x.id === st.activeChapterId);
            const p = c?.pages.find(x => x.id === st.activePageId);
            return p?.content || '';
        """)
        assert surviving_text == "Text napsaný během GET synchronizace + dodatek během PUT!", f"Úpravy během synchronizace byly přepsány! Aktuální text: {surviving_text!r}"
        print("[PASS] 9. Bullet-proof synchronizace: úpravy během GET i PUT přežily 100 % + ochrana konfliktu bez ztráty dat")
        print("\nVŠECHNY WEBOVÉ E2E TESTY PROŠLY ÚSPĚŠNĚ!")

    finally:
        if cdp:
            cdp.close()
        if browser_proc:
            browser_proc.terminate()
            browser_proc.wait(timeout=5)
        if server_proc:
            server_proc.terminate()
            server_proc.wait(timeout=5)
        shutil.rmtree(user_data_dir, ignore_errors=True)


def _http_ok(url: str) -> bool:
    try:
        with urllib.request.urlopen(url, timeout=1) as r:
            return r.status == 200
    except Exception:
        return False


if __name__ == "__main__":
    run_tests()

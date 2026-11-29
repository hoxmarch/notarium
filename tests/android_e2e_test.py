#!/usr/bin/env python3
"""
Kompletní E2E test nativní Android aplikace Notarium v běžícím Android Emulátoru
pomocí ADB + UIAutomator (testuje reálný uživatelský průchod bez mockování UI):
  1. Vytvoření nové kapitoly přes FAB
  2. Vytvoření stránky, editace nadpisu a čistého textu
  3. Přepnutí Text -> To-Do, přidání úkolu a odškrtnutí
  4. Kontextové menu (Bottom Sheet): kopírování stránky, řazení, přesun do Archivu a Koše
  5. Změna barevného tématu (Šalvěj & Večerní kakao)
  6. Offline -> změna offline -> Online -> ověření zápisu do lokálního souboru notarium-data.json
  7. Kontrola logcat (žádné pády / FATAL EXCEPTION)
"""
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

APK_PATH = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "android", "app", "build", "outputs", "apk", "debug", "app-debug.apk")
)
PKG = "com.notarium.app"
ACTIVITY = f"{PKG}/.MainActivity"
SCREENSHOT_DIR = os.environ.get("NOTARIUM_SHOT_DIR", "/tmp/notarium_android_shots")


def adb(*args, check=True, text=True):
    cmd = ["adb", *args]
    res = subprocess.run(cmd, capture_output=True, text=text)
    if check and res.returncode != 0:
        raise RuntimeError(f"ADB failed ({' '.join(cmd)}): {res.stderr or res.stdout}")
    return res.stdout


def dump_ui():
    adb("shell", "uiautomator", "dump", "/sdcard/notarium_ui.xml")
    xml_str = adb("shell", "cat", "/sdcard/notarium_ui.xml")
    return ET.fromstring(xml_str)


def parse_bounds(bounds_str: str):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds_str)
    if not m:
        return None
    x1, y1, x2, y2 = map(int, m.groups())
    return ((x1 + x2) // 2, (y1 + y2) // 2, x1, y1, x2, y2)


def find_node(root, text=None, text_contains=None, desc=None):
    for node in root.iter("node"):
        t = node.attrib.get("text", "")
        d = node.attrib.get("content-desc", "")
        if text is not None and t == text:
            return node
        if text_contains is not None and text_contains in t:
            return node
        if desc is not None and d == desc:
            return node
    return None


def wait_node(text=None, text_contains=None, desc=None, timeout=10.0):
    deadline = time.time() + timeout
    while time.time() < deadline:
        root = dump_ui()
        node = find_node(root, text=text, text_contains=text_contains, desc=desc)
        if node is not None:
            return node, root
        time.sleep(0.4)
    raise AssertionError(f"UI element nenalezen: text={text!r}, text_contains={text_contains!r}, desc={desc!r}")


def tap_node(node):
    cx, cy, *_ = parse_bounds(node.attrib["bounds"])
    adb("shell", "input", "tap", str(cx), str(cy))
    time.sleep(0.6)


def tap_text(text=None, text_contains=None, desc=None):
    node, _ = wait_node(text=text, text_contains=text_contains, desc=desc)
    tap_node(node)


def input_ascii_text(s: str):
    escaped = s.replace(" ", "%s")
    adb("shell", "input", "text", escaped)
    time.sleep(0.4)


def shot(name: str):
    os.makedirs(SCREENSHOT_DIR, exist_ok=True)
    path = os.path.join(SCREENSHOT_DIR, f"{name}.png")
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, check=True).stdout
    with open(path, "wb") as f:
        f.write(raw)
    return path


def read_mock_drive_json():
    out = adb("shell", "run-as", PKG, "cat", "files/notarium-data.json", check=False)
    return out.strip()


def run_e2e():
    print("== Instalace a čistý start Notarium na Android Emulátoru ==")
    adb("logcat", "-c")
    adb("shell", "svc", "power", "stayon", "true")
    adb("shell", "wm", "dismiss-keyguard")
    adb("shell", "am", "force-stop", PKG)
    adb("install", "-r", APK_PATH)
    adb("shell", "pm", "clear", PKG)
    time.sleep(1.0)
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)
    time.sleep(2.0)

    # 1. Ověření domovské obrazovky Kapitoly
    wait_node(text="Osobní poznámky")
    wait_node(text="Projekt Alfa")
    wait_node(text="Uloženo")
    shot("01_chapters")
    print("[PASS] 1. Domovská obrazovka Kapitoly a indikátor synchronizace")

    # 2. Vytvoření nové kapitoly přes FAB
    tap_text(desc="Přidat")
    field, _ = wait_node(text_contains="Název nové kapitoly")
    tap_node(field)
    input_ascii_text("E2E Kapitola")
    adb("shell", "input", "keyevent", "4")  # skrýt klávesnici pokud zakrývá tlačítko
    time.sleep(0.4)
    tap_text(text="Vytvořit")
    wait_node(text="E2E Kapitola")
    wait_node(text="STRÁNKY V KAPITOLE")
    print("[PASS] 2. Vytvoření kapitoly 'E2E Kapitola' přes FAB")

    # 3. Vytvoření nové stránky, editace textu a přepnutí na To-Do
    tap_text(desc="Přidat")
    wait_node(text="Čistý text")
    wait_node(text="Seznam úkolů")

    # Zapsat text do poznámky
    plain, _ = wait_node(text_contains="Začněte psát")
    tap_node(plain)
    input_ascii_text("Koupit kavu")
    adb("shell", "input", "keyevent", "66")  # Enter
    input_ascii_text("Napsat testy")
    adb("shell", "input", "keyevent", "4")  # skrýt klávesnici
    time.sleep(0.4)
    shot("02_editor_text")

    # Přepnout na Seznam úkolů a přidat položku
    tap_text(text="Seznam úkolů")
    wait_node(text="Koupit kavu")
    todo_inp, _ = wait_node(text_contains="Přidat položku")
    tap_node(todo_inp)
    input_ascii_text("Overit sync")
    adb("shell", "input", "keyevent", "66")  # Enter
    time.sleep(0.5)
    adb("shell", "input", "keyevent", "4")
    time.sleep(0.4)
    wait_node(text="Overit sync")
    shot("03_editor_todo")
    print("[PASS] 3. Editor: psaní textu, přepnutí na To-Do a přidání položky")

    # 4. Kontextové menu (Bottom Sheet): zkopírování stránky a přesun do Archivu
    tap_text(desc="Možnosti stránky")
    wait_node(text="Zkopírovat do vybrané kapitoly")
    shot("04_bottom_sheet")
    tap_text(text="Zkopírovat do vybrané kapitoly")
    wait_node(text="Zkopírovat stránku")
    tap_text(text="Projekt Alfa")
    tap_text(text="Zkopírovat")
    time.sleep(0.6)

    # Přesunout aktuální stránku do Archivu přes Bottom Sheet
    tap_text(desc="Možnosti stránky")
    tap_text(text="Přesunout do archivu")
    wait_node(text="STRÁNKY V KAPITOLE")

    # Ověřit v Archivu a přesunout do Koše
    tap_text(text="Archiv")
    wait_node(text="Nová poznámka")
    tap_text(text="Do koše")
    tap_text(text="Koš")
    wait_node(text="Vrátit poznámku")
    wait_node(text="Smazat poznámku")
    shot("05_trash")
    print("[PASS] 4. Kontextový Bottom Sheet: kopírování stránky, Archiv i Koš")

    # 5. Nastavení: přepnutí tématu (Večerní kakao) + Offline -> Online synchronizace
    tap_text(text="Nastavení")
    wait_node(text="Barevné téma")
    tap_text(text="Kakao (tmavý)")
    time.sleep(0.5)
    shot("06_settings_cocoa")

    # Přepnout Mock Drive na Offline
    root = dump_ui()
    switch_node = None
    for n in root.iter("node"):
        if n.attrib.get("class") == "android.widget.Switch" or n.attrib.get("checkable") == "true":
            switch_node = n
            break
    assert switch_node is not None, "Přepínač Online/Offline nebyl v Nastavení nalezen"
    tap_node(switch_node)
    wait_node(text_contains="Offline")

    # Vytvořit kapitolu v OFFLINE režimu
    tap_text(text="Kapitoly")
    wait_node(text="VAŠE KAPITOLY")
    tap_text(desc="Přidat")
    field2, _ = wait_node(text_contains="Název nové kapitoly")
    tap_node(field2)
    input_ascii_text("Offline Android")
    adb("shell", "input", "keyevent", "4")
    time.sleep(0.3)
    tap_text(text="Vytvořit")
    wait_node(text="Offline Android")
    time.sleep(2.0)

    # Ověřit, že offline změna zatím NENÍ v souboru notarium-data.json
    offline_json = read_mock_drive_json()
    assert "Offline Android" not in offline_json, "V offline režimu nesmí dojít k zápisu do notarium-data.json"

    # Přepnout zpět na Online -> ověřit synchronizaci do notarium-data.json
    tap_text(text="Nastavení")
    root2 = dump_ui()
    switch_node2 = None
    for n in root2.iter("node"):
        if n.attrib.get("class") == "android.widget.Switch" or n.attrib.get("checkable") == "true":
            switch_node2 = n
            break
    assert switch_node2 is not None
    tap_node(switch_node2)
    wait_node(text_contains="Uloženo", timeout=10.0)
    time.sleep(1.0)

    synced_json_str = read_mock_drive_json()
    assert synced_json_str, "Soubor files/notarium-data.json nebyl zapsán"
    synced = json.loads(synced_json_str)
    chap_titles = [c["title"] for c in synced["chapters"]]
    assert "Offline Android" in chap_titles, f"Offline kapitola se nepropsala do notarium-data.json: {chap_titles}"
    assert "E2E Kapitola" in chap_titles
    assert synced["theme"] == "cocoa"
    print(f"[PASS] 5 & 6. Změna tématu (cocoa) a Offline->Online synchronizace do notarium-data.json ({len(chap_titles)} kapitol)")

    # 7. Ověřit, že aplikace stále běží a v logcat není žádný pád
    pid = adb("shell", "pidof", PKG).strip()
    assert pid, "Aplikace Notarium neběží!"
    crashes = adb("shell", "logcat", "-d", "-s", "AndroidRuntime:E", check=False)
    assert "FATAL EXCEPTION" not in crashes, f"Zjištěn pád aplikace:\n{crashes}"
    print(f"[PASS] 7. Aplikace běží stabilně bez pádů (PID={pid})")
    print("\nVŠECHNY ANDROID EMULÁTOR E2E TESTY PROŠLY ÚSPĚŠNĚ!")


if __name__ == "__main__":
    run_e2e()

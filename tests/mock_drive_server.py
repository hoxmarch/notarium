#!/usr/bin/env python3
"""
Lokální vývojový a testovací HTTP server pro Notarium Web (index.html / notarium-web.html).
Poskytuje:
  - Statické soubory projektu (index.html, notarium-web.html, sw.js, manifest.webmanifest, Notarium.png)
  - In-memory mock GitHub Contents API pod /mock-github/repos/{owner}/{repo}/... pro automatizované E2E testy
"""
import argparse
import base64
import hashlib
import http.server
import json
import os
import socketserver
import sys

ROOT_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
MOCK_GITHUB_FILES = {}
EXPECTED_MOCK_TOKEN = "test_github_pat_notarium_123"


class NotariumDevHandler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=ROOT_DIR, **kwargs)

    def end_headers(self):
        self.send_header("Cache-Control", "no-store")
        super().end_headers()

    def _send_json(self, code: int, obj: dict):
        payload = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.end_headers()
        self.wfile.write(payload)

    def _check_mock_auth(self) -> bool:
        auth = self.headers.get("Authorization", "")
        if auth != f"Bearer {EXPECTED_MOCK_TOKEN}":
            self._send_json(401, {"message": "Bad credentials"})
            return False
        return True

    def do_GET(self):
        path = self.path.split("?")[0]
        if path == "/":
            self.path = "/index.html"
            return super().do_GET()

        if path.startswith("/mock-github/repos/"):
            if not self._check_mock_auth():
                return
            rest = path[len("/mock-github/repos/"):]
            parts = rest.split("/")
            # GET /mock-github/repos/{owner}/{repo}
            if len(parts) == 2:
                repo = f"{parts[0]}/{parts[1]}"
                if repo == "hoxmarch/vault-notarium":
                    self._send_json(200, {"full_name": repo, "private": True})
                else:
                    self._send_json(404, {"message": "Not Found"})
                return
            # GET /mock-github/repos/{owner}/{repo}/contents/{file}
            if len(parts) >= 4 and parts[2] == "contents":
                key = f"{parts[0]}/{parts[1]}/{'/'.join(parts[3:])}"
                entry = MOCK_GITHUB_FILES.get(key)
                if not entry:
                    self._send_json(404, {"message": "Not Found"})
                    return
                self._send_json(200, {
                    "name": parts[-1],
                    "path": "/".join(parts[3:]),
                    "sha": entry["sha"],
                    "encoding": "base64",
                    "content": entry["content_b64"],
                })
                return
            self._send_json(404, {"message": "Not Found"})
            return

        return super().do_GET()

    def do_PUT(self):
        path = self.path.split("?")[0]
        if path.startswith("/mock-github/repos/"):
            if not self._check_mock_auth():
                return
            rest = path[len("/mock-github/repos/"):]
            parts = rest.split("/")
            if len(parts) >= 4 and parts[2] == "contents":
                length = int(self.headers.get("Content-Length", "0"))
                body = json.loads(self.rfile.read(length).decode("utf-8"))
                key = f"{parts[0]}/{parts[1]}/{'/'.join(parts[3:])}"
                existing = MOCK_GITHUB_FILES.get(key)
                req_sha = body.get("sha")
                if existing and req_sha != existing["sha"]:
                    self._send_json(409, {"message": "SHA conflict"})
                    return
                content_b64 = body["content"]
                raw = base64.b64decode(content_b64)
                new_sha = hashlib.sha1(raw).hexdigest()
                MOCK_GITHUB_FILES[key] = {
                    "sha": new_sha,
                    "content_b64": content_b64,
                    "raw_text": raw.decode("utf-8"),
                }
                self._send_json(200 if existing else 201, {
                    "content": {"name": parts[-1], "sha": new_sha}
                })
                return
            self._send_json(404, {"message": "Not Found"})
            return

        self.send_response(404)
        self.end_headers()

    def do_DELETE(self):
        path = self.path.split("?")[0]
        if path == "/mock-github/reset":
            MOCK_GITHUB_FILES.clear()
            self._send_json(200, {"status": "cleared"})
            return
        self.send_response(404)
        self.end_headers()

    def log_message(self, format, *args):
        sys.stderr.write(f"[notarium-server] {format % args}\n")


def main():
    parser = argparse.ArgumentParser(description="Notarium local HTTP server")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--host", default="127.0.0.1")
    args = parser.parse_args()

    socketserver.TCPServer.allow_reuse_address = True
    with socketserver.TCPServer((args.host, args.port), NotariumDevHandler) as httpd:
        print(f"Notarium server running at http://{args.host}:{args.port}/index.html", flush=True)
        httpd.serve_forever()


if __name__ == "__main__":
    main()

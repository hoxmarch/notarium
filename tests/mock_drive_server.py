#!/usr/bin/env python3
"""
Lokální vývojový a testovací server pro Notarium Web (notarium-web.html).
Poskytuje:
  - GET / nebo /notarium-web.html -> servíruje notarium-web.html
  - GET /api/mock-drive/notarium-data.json -> čte lokální soubor notarium-data.json
  - PUT /api/mock-drive/notarium-data.json -> zapisuje lokální soubor notarium-data.json
  - DELETE /api/mock-drive/notarium-data.json -> smaže lokální soubor (pro čistý start testů)
"""
import argparse
import http.server
import json
import os
import socketserver
import sys

ROOT_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
DATA_FILE = os.path.join(ROOT_DIR, "notarium-data.json")


class NotariumMockDriveHandler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=ROOT_DIR, **kwargs)

    def end_headers(self):
        self.send_header("Cache-Control", "no-store")
        super().end_headers()

    def do_GET(self):
        if self.path == "/":
            self.path = "/notarium-web.html"
            return super().do_GET()

        if self.path.split("?")[0] == "/api/mock-drive/notarium-data.json":
            if not os.path.exists(DATA_FILE):
                self.send_response(404)
                self.send_header("Content-Type", "application/json")
                self.end_headers()
                self.wfile.write(b"{}")
                return
            with open(DATA_FILE, "rb") as f:
                data = f.read()
            self.send_response(200)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.end_headers()
            self.wfile.write(data)
            return

        return super().do_GET()

    def do_PUT(self):
        if self.path.split("?")[0] == "/api/mock-drive/notarium-data.json":
            length = int(self.headers.get("Content-Length", "0"))
            body = self.rfile.read(length)
            try:
                parsed = json.loads(body.decode("utf-8"))
                with open(DATA_FILE, "w", encoding="utf-8") as f:
                    json.dump(parsed, f, ensure_ascii=False, indent=2)
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.end_headers()
                self.wfile.write(b'{"status":"ok"}')
            except Exception as exc:
                self.send_response(400)
                self.send_header("Content-Type", "application/json")
                self.end_headers()
                self.wfile.write(json.dumps({"error": str(exc)}).encode("utf-8"))
            return

        self.send_response(404)
        self.end_headers()

    def do_DELETE(self):
        if self.path.split("?")[0] == "/api/mock-drive/notarium-data.json":
            if os.path.exists(DATA_FILE):
                os.remove(DATA_FILE)
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(b'{"status":"deleted"}')
            return
        self.send_response(404)
        self.end_headers()

    def log_message(self, format, *args):
        sys.stderr.write(f"[mock-drive] {format % args}\n")


def main():
    parser = argparse.ArgumentParser(description="Notarium LocalMockDriveProvider HTTP server")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--host", default="127.0.0.1")
    args = parser.parse_args()

    socketserver.TCPServer.allow_reuse_address = True
    with socketserver.TCPServer((args.host, args.port), NotariumMockDriveHandler) as httpd:
        print(f"Notarium server running at http://{args.host}:{args.port}/notarium-web.html", flush=True)
        print(f"Mock Drive file: {DATA_FILE}", flush=True)
        httpd.serve_forever()


if __name__ == "__main__":
    main()

"""Tests for tools/balearic.py against an in-process mock phone server."""
import json
import os
import subprocess
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer

CLI = os.path.join(os.path.dirname(__file__), "..", "tools", "balearic.py")
TOKEN = "t0k"


class Phone(BaseHTTPRequestHandler):
    uploads = []

    def log_message(self, *a):
        pass

    def _send(self, code, obj):
        b = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def _auth(self):
        if self.headers.get("Authorization") != "Bearer " + TOKEN:
            self._send(401, {"error": "unauthorized"})
            return False
        return True

    def do_GET(self):
        if not self._auth():
            return
        if self.path == "/api/tools":
            return self._send(200, [{"name": "ui_tree", "description": "tree"}])
        if self.path.startswith("/api/files"):
            b = b"FILEDATA"
            self.send_response(200); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
            return
        self._send(404, {})

    def do_POST(self):
        n = int(self.headers.get("Content-Length", 0))
        body = self.rfile.read(n)
        if not self._auth():
            return
        if self.path == "/mcp":
            m = json.loads(body)
            if "id" not in m:
                self.send_response(202); self.send_header("Content-Length", "0"); self.end_headers()
                return
            return self._send(200, {"jsonrpc": "2.0", "id": m["id"], "result": {"method": m["method"]}})
        name = self.path.rsplit("/", 1)[-1]
        args = json.loads(body or b"{}")
        if name == "fail":
            return self._send(422, {"content": [{"type": "text", "text": "boom"}], "isError": True})
        self._send(200, {"content": [{"type": "text", "text": f"{name} {json.dumps(args, sort_keys=True)}"},
                                     {"type": "image", "data": "aGk=", "mimeType": "image/jpeg"}], "isError": False})

    def do_PUT(self):
        n = int(self.headers.get("Content-Length", 0))
        body = self.rfile.read(n)
        if not self._auth():
            return
        Phone.uploads.append((self.path, body))
        res = {"path": "/x", "bytes": len(body)}
        if "install=1" in self.path:
            res["install"] = {"content": [{"type": "text", "text": "Installed ok"}], "isError": False}
        self._send(200, res)


class CliTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.srv = HTTPServer(("127.0.0.1", 0), Phone)
        threading.Thread(target=cls.srv.serve_forever, daemon=True).start()
        cls.url = f"http://127.0.0.1:{cls.srv.server_address[1]}"
        cls.tmp = tempfile.mkdtemp()

    @classmethod
    def tearDownClass(cls):
        cls.srv.shutdown()

    def run_cli(self, *args, token=TOKEN, url=None, stdin=None):
        env = dict(os.environ, BALEARIC_URL=url or self.url, BALEARIC_TOKEN=token)
        env.pop("BALEARIC_PROXY", None)
        return subprocess.run([sys.executable, CLI, *args], env=env, cwd=self.tmp, input=stdin,
                              capture_output=True, text=True, timeout=30)

    def test_tools(self):
        r = self.run_cli("tools")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("ui_tree", r.stdout)

    def test_bad_token(self):
        r = self.run_cli("tools", token="nope")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("401", r.stderr)

    def test_tap_and_image_saved(self):
        r = self.run_cli("tap", "3")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn('tap {"element": 3}', r.stdout)
        self.assertIn("image saved", r.stdout)

    def test_tap_xy(self):
        r = self.run_cli("tap", "10", "20")
        self.assertIn('"x": 10', r.stdout)

    def test_tool_error_exit_code(self):
        r = self.run_cli("call", "fail")
        self.assertEqual(r.returncode, 2)
        self.assertIn("boom", r.stdout)

    def test_install(self):
        apk = os.path.join(self.tmp, "app.apk")
        with open(apk, "wb") as f:
            f.write(b"PK\x03\x04fake")
        r = self.run_cli("install", apk, "--launch")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("Installed ok", r.stdout)
        path, body = Phone.uploads[-1]
        self.assertIn("install=1", path)
        self.assertIn("launch=1", path)
        self.assertEqual(body, b"PK\x03\x04fake")

    def test_pull(self):
        r = self.run_cli("pull", "/sdcard/Balearic/a", "out.bin")
        self.assertEqual(r.returncode, 0, r.stderr)
        with open(os.path.join(self.tmp, "out.bin"), "rb") as f:
            self.assertEqual(f.read(), b"FILEDATA")

    def test_mcp_bridge(self):
        msgs = "\n".join([
            json.dumps({"jsonrpc": "2.0", "id": 1, "method": "initialize"}),
            json.dumps({"jsonrpc": "2.0", "method": "notifications/initialized"}),
            json.dumps({"jsonrpc": "2.0", "id": 2, "method": "tools/list"}),
        ]) + "\n"
        r = self.run_cli("mcp", stdin=msgs)
        lines = [json.loads(l) for l in r.stdout.strip().splitlines()]
        self.assertEqual([l["id"] for l in lines], [1, 2])

    def test_mcp_bridge_survives_unreachable_phone(self):
        msgs = json.dumps({"jsonrpc": "2.0", "id": 9, "method": "ping"}) + "\n"
        r = self.run_cli("mcp", url="http://127.0.0.1:1", stdin=msgs)
        self.assertEqual(r.returncode, 0)
        self.assertEqual(json.loads(r.stdout)["error"]["code"], -32000)

    def test_missing_config(self):
        r = self.run_cli("tools", token="")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("BALEARIC_URL", r.stderr)


if __name__ == "__main__":
    unittest.main()

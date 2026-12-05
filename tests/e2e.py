#!/usr/bin/env python3
"""
End-to-end checks against a live Balearic server (run by scripts/e2e.sh on an emulator).
Shizuku is not available in CI, so shell-backed tools are checked for a clean error instead.
"""
import base64
import json
import os
import sys
import time
import urllib.error
import urllib.request

URL = os.environ["BALEARIC_URL"].rstrip("/")
TOKEN = os.environ["BALEARIC_TOKEN"]
OUT = os.environ.get("E2E_OUT", "e2e-out")
_opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

passed, failed = [], []


def http(method, path, body=None, token=TOKEN, ctype="application/json"):
    r = urllib.request.Request(URL + path, data=body, method=method)
    if token is not None:
        r.add_header("Authorization", "Bearer " + token)
    if body is not None:
        r.add_header("Content-Type", ctype)
    try:
        with _opener.open(r, timeout=120) as resp:
            return resp.status, resp.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def tool(name, args=None):
    status, body = http("POST", "/api/tools/" + name, json.dumps(args or {}).encode())
    return status, json.loads(body)


def text_of(res):
    return "\n".join(c["text"] for c in res.get("content", []) if c.get("type") == "text")


def mcp(method, params=None, id_=1):
    msg = {"jsonrpc": "2.0", "method": method}
    if id_ is not None:
        msg["id"] = id_
    if params is not None:
        msg["params"] = params
    status, body = http("POST", "/mcp", json.dumps(msg).encode())
    return status, (json.loads(body) if body else None)


def check(name, fn):
    try:
        fn()
        passed.append(name)
        print(f"PASS {name}")
    except Exception as e:  # noqa: BLE001
        failed.append(name)
        print(f"FAIL {name}: {e}")


def wait_server():
    end = time.time() + 60
    while time.time() < end:
        try:
            status, _ = http("GET", "/", token=None)
            if status == 200:
                return
        except Exception:  # noqa: BLE001
            pass
        time.sleep(1)
    raise SystemExit("server never came up")


def wait_a11y():
    end = time.time() + 45
    while time.time() < end:
        _, r = tool("device_info")
        if json.loads(text_of(r)).get("accessibility"):
            return
        time.sleep(1.5)
    raise AssertionError("accessibility service never connected")


# ---------------------------------------------------------------- tests

def t_root():
    status, body = http("GET", "/", token=None)
    assert status == 200 and json.loads(body)["name"] == "balearic", body


def t_auth():
    status, _ = http("GET", "/api/tools", token="wrong")
    assert status == 401, status
    status, _ = http("GET", "/api/tools", token=None)
    assert status == 401, status


def t_mcp_handshake():
    status, r = mcp("initialize", {"protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": {"name": "e2e", "version": "1"}})
    assert status == 200, status
    assert r["result"]["serverInfo"]["name"] == "balearic", r
    assert r["result"]["protocolVersion"] == "2025-06-18", r
    status, r = mcp("notifications/initialized", id_=None)
    assert status == 202, status
    status, r = mcp("tools/list", id_=2)
    names = {t["name"] for t in r["result"]["tools"]}
    for n in ("ui_tree", "screenshot", "tap", "install_apk", "logcat"):
        assert n in names, f"{n} missing"
    assert "shell" not in names, "shell must be hidden while Protect my files is on"
    status, body = http("POST", "/mcp", b"{not json")
    assert json.loads(body)["error"]["code"] == -32700, body


def t_mcp_tool_call():
    _, r = mcp("tools/call", {"name": "device_info", "arguments": {}}, id_=3)
    info = json.loads(r["result"]["content"][0]["text"])
    assert info["sdk"] >= 30 and info["protect_files"] is True, info


def t_ui_tree():
    # Balearic's own Compose UI must be readable (it's in front at this point).
    status, r = tool("ui_tree")
    t = text_of(r)
    with open(os.path.join(OUT, "app-tree.txt"), "w") as f:
        f.write(t)
    assert status == 200 and "Setup" in t and "[1]" in t, t[:500]
    status, r = tool("key", {"key": "home"})
    assert status == 200, text_of(r)
    _, r = tool("current_app")
    assert "dev.balearic" not in text_of(r), "home key did not leave the app: " + text_of(r)


def t_screenshot():
    status, r = tool("screenshot", {"grid": True})
    assert status == 200, text_of(r)
    img = next(c for c in r["content"] if c["type"] == "image")
    data = base64.b64decode(img["data"])
    assert data[:3] == b"\xff\xd8\xff", "not a JPEG"
    with open(os.path.join(OUT, "screenshot-grid.jpg"), "wb") as f:
        f.write(data)


def t_launch_and_navigate():
    status, r = tool("launch_app", {"package": "com.android.settings", "observe": "none"})
    assert status == 200, text_of(r)
    status, r = tool("wait_for", {"text": "Settings", "timeout_ms": 15000})
    assert status == 200, text_of(r)[:400]
    _, r = tool("current_app")
    assert "com.android.settings" in text_of(r), text_of(r)
    status, r = tool("tap", {"text": "Apps"})
    assert status == 200, text_of(r)[:400]
    _, r = tool("ui_tree")
    with open(os.path.join(OUT, "settings-apps-tree.txt"), "w") as f:
        f.write(text_of(r))
    status, r = tool("key", {"key": "back"})
    assert status == 200, text_of(r)


def t_scroll_and_type():
    tool("launch_app", {"package": "com.android.settings", "observe": "none"})
    tool("wait_for", {"text": "Settings", "timeout_ms": 15000})
    status, r = tool("scroll", {"direction": "down"})
    assert status == 200, text_of(r)[:300]
    # Settings search field
    status, r = tool("tap", {"text": "Search"})
    if status == 200:
        time.sleep(1)
        status, r = tool("type_text", {"text": "wifi"})
        assert status == 200, text_of(r)[:300]
    tool("key", {"key": "home", "observe": "none"})


def t_element_errors():
    status, r = tool("tap", {"element": 99999})
    assert status == 422 and "ui_tree" in text_of(r), text_of(r)
    status, r = tool("tap", {})
    assert status == 422, r
    status, r = tool("nope")
    assert status == 422 and "unknown tool" in text_of(r), r


def t_shell_unavailable_is_clean():
    status, r = tool("logcat", {"lines": 5})
    assert status == 422 and "Shizuku" in text_of(r), text_of(r)


def t_protect_files():
    status, r = tool("read_file", {"path": "/sdcard/DCIM/x.jpg"})
    assert status == 422 and "Protect my files" in text_of(r), text_of(r)
    status, r = tool("read_file", {"path": "/sdcard/Balearic/../DCIM/x"})
    assert status == 422, text_of(r)
    status, body = http("PUT", "/api/upload?dest=/sdcard/DCIM/evil.txt", b"x", ctype="application/octet-stream")
    assert status == 403, (status, body)
    status, body = http("GET", "/api/files?path=/sdcard/DCIM/a.jpg")
    assert status == 403, (status, body)


def t_upload():
    status, body = http("PUT", "/api/upload?name=hello.txt", b"hello", ctype="application/octet-stream")
    j = json.loads(body)
    assert status == 200 and j["bytes"] == 5, body


def t_audit():
    status, body = http("GET", "/api/audit")
    t = body.decode()
    assert status == 200 and "ui_tree" in t and "REJECTED bad token" in t, t[-800:]


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    wait_server()
    check("root endpoint", t_root)
    check("auth required", t_auth)
    check("mcp handshake", t_mcp_handshake)
    check("accessibility connects", wait_a11y)
    check("mcp tool call", t_mcp_tool_call)
    check("ui_tree", t_ui_tree)
    check("screenshot", t_screenshot)
    check("launch + navigate settings", t_launch_and_navigate)
    check("scroll + type", t_scroll_and_type)
    check("element errors", t_element_errors)
    check("shell tools fail cleanly without Shizuku", t_shell_unavailable_is_clean)
    check("protect my files", t_protect_files)
    check("upload", t_upload)
    check("audit log", t_audit)
    print(f"\n{len(passed)} passed, {len(failed)} failed")
    sys.exit(1 if failed else 0)

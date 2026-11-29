#!/usr/bin/env python3
"""
balearic — agent-side CLI + MCP stdio bridge for a Balearic phone.
Python 3.8+, standard library only. Works on Linux, macOS, Windows.

Config (env vars):
  BALEARIC_URL     http://100.x.y.z:8765   (phone's Tailscale IP + port)
  BALEARIC_TOKEN   token shown in the Balearic app
  BALEARIC_PROXY   optional HTTP proxy to reach the phone, e.g. http://127.0.0.1:1055
                   (set by tools/cloud-tailscale.sh for userspace Tailscale)

Commands:
  balearic tools                         list tools
  balearic call <tool> ['{"json":1}']    call a tool, print text, save images to ./balearic-shots/
  balearic tree                          shortcut for ui_tree
  balearic screenshot [out.jpg] [--grid] save a screenshot
  balearic tap <element-id | x y>
  balearic install <app.apk> [--launch]  upload + silent install
  balearic push <local> <remote-path>    copy a file to the phone
  balearic pull <remote-path> <local>    copy a file from the phone
  balearic logs [package]                logcat for a package
  balearic crashes [package]
  balearic audit                         recent tool-call audit log
  balearic mcp                           run as an MCP stdio server (for clients without HTTP MCP or behind a proxy)
"""
import base64, json, os, sys, time, urllib.parse, urllib.request

URL = os.environ.get("BALEARIC_URL", "").rstrip("/")
TOKEN = os.environ.get("BALEARIC_TOKEN", "")
PROXY = os.environ.get("BALEARIC_PROXY", "")

# Ignore the ambient HTTP(S)_PROXY: the phone is on the tailnet, not the internet.
_opener = urllib.request.build_opener(urllib.request.ProxyHandler({"http": PROXY, "https": PROXY} if PROXY else {}))


class Unreachable(Exception):
    pass


def die(msg, code=1):
    print(msg, file=sys.stderr)
    sys.exit(code)


def req(method, path, data=None, ctype="application/json", timeout=900):
    if not URL or not TOKEN:
        die("Set BALEARIC_URL and BALEARIC_TOKEN (copy them from the Balearic app).")
    r = urllib.request.Request(URL + path, data=data, method=method)
    r.add_header("Authorization", "Bearer " + TOKEN)
    if data is not None:
        r.add_header("Content-Type", ctype)
    try:
        with _opener.open(r, timeout=timeout) as resp:
            return resp.status, resp.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()
    except (urllib.error.URLError, OSError) as e:
        raise Unreachable(f"cannot reach phone at {URL}: {e.reason}. Is Tailscale up on both ends and the Balearic server running?")


def call(tool, args=None):
    status, body = req("POST", "/api/tools/" + tool, json.dumps(args or {}).encode())
    try:
        return json.loads(body)
    except ValueError:
        die(f"HTTP {status}: {body[:500].decode(errors='replace')}")


def show(result, shot_path=None):
    for c in result.get("content", []):
        if c.get("type") == "text":
            print(c["text"])
        elif c.get("type") == "image":
            ext = "png" if c.get("mimeType") == "image/png" else "jpg"
            p = shot_path or os.path.join("balearic-shots", time.strftime("%Y%m%d-%H%M%S") + "." + ext)
            os.makedirs(os.path.dirname(p) or ".", exist_ok=True)
            with open(p, "wb") as f:
                f.write(base64.b64decode(c["data"]))
            print(f"[image saved: {p}]")
    if result.get("isError"):
        sys.exit(2)


def mcp_bridge():
    """Relay newline-delimited JSON-RPC on stdio to the phone's /mcp endpoint."""
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            msg = json.loads(line)
        except ValueError:
            continue
        try:
            status, body = req("POST", "/mcp", line.encode())
        except Unreachable as e:  # keep the bridge alive; the phone may come back
            if isinstance(msg, dict) and "id" in msg:
                sys.stdout.write(json.dumps({"jsonrpc": "2.0", "id": msg["id"], "error": {"code": -32000, "message": str(e)}}) + "\n")
                sys.stdout.flush()
            continue
        if status == 202 or not body:
            continue
        if status >= 400 and isinstance(msg, dict) and "id" in msg:
            body = json.dumps({"jsonrpc": "2.0", "id": msg["id"],
                               "error": {"code": -32000, "message": f"HTTP {status}: {body[:300].decode(errors='replace')}"}}).encode()
        sys.stdout.write(body.decode() + "\n")
        sys.stdout.flush()


def main(argv):
    if not argv or argv[0] in ("-h", "--help", "help"):
        print(__doc__)
        return
    cmd, rest = argv[0], argv[1:]
    if cmd == "mcp":
        mcp_bridge()
    elif cmd == "tools":
        status, body = req("GET", "/api/tools")
        if status != 200:
            die(f"HTTP {status}: {body[:300].decode(errors='replace')}")
        for t in json.loads(body):
            print(f"{t['name']:22} {t['description'][:100]}")
    elif cmd == "call":
        if not rest:
            die("usage: balearic call <tool> ['{json args}']")
        show(call(rest[0], json.loads(rest[1]) if len(rest) > 1 else {}))
    elif cmd == "tree":
        show(call("ui_tree"))
    elif cmd == "screenshot":
        out = next((a for a in rest if not a.startswith("--")), None)
        show(call("screenshot", {"grid": "--grid" in rest, "quality": 80}), out)
    elif cmd == "tap":
        args = {"element": int(rest[0])} if len(rest) == 1 else {"x": int(rest[0]), "y": int(rest[1])}
        show(call("tap", args))
    elif cmd == "install":
        if not rest:
            die("usage: balearic install app.apk [--launch]")
        apk = rest[0]
        q = urllib.parse.urlencode({"install": 1, "launch": int("--launch" in rest), "name": os.path.basename(apk)})
        with open(apk, "rb") as f:
            status, body = req("PUT", "/api/upload?" + q, f.read(), "application/vnd.android.package-archive")
        res = json.loads(body)
        inst = res.get("install", {})
        for c in inst.get("content", []):
            if c.get("type") == "text":
                print(c["text"])
        if status >= 400 or inst.get("isError"):
            die(f"install failed (HTTP {status}): {res.get('error', '')}", 2)
    elif cmd == "push":
        local, remote = rest
        q = urllib.parse.urlencode({"dest": remote, "name": os.path.basename(local)})
        with open(local, "rb") as f:
            status, body = req("PUT", "/api/upload?" + q, f.read(), "application/octet-stream")
        print(body.decode())
        if status >= 400:
            sys.exit(2)
    elif cmd == "pull":
        remote, local = rest
        status, body = req("GET", "/api/files?" + urllib.parse.urlencode({"path": remote}))
        if status != 200:
            die(f"HTTP {status}: {body[:300].decode(errors='replace')}", 2)
        with open(local, "wb") as f:
            f.write(body)
        print(f"saved {len(body)} bytes to {local}")
    elif cmd == "logs":
        show(call("logcat", {"package": rest[0]} if rest else {}))
    elif cmd == "crashes":
        show(call("get_crashes", {"package": rest[0]} if rest else {}))
    elif cmd == "audit":
        _, body = req("GET", "/api/audit")
        print(body.decode())
    else:
        die(f"unknown command '{cmd}'. Run 'balearic help'.")


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except Unreachable as e:
        die(str(e))

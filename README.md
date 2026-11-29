# Balearic

Turn a spare Android phone into a test device that **any AI agent** (Claude, GPT, Gemini, or anything that speaks MCP or HTTP) can drive with no emulator: it can see the screen, tap, type, install APKs, read logs and crashes, run instrumented tests, and stress-test apps.

```
Agent (cloud or PC) ──MCP/HTTP over Tailscale──▶ Balearic app on the phone
                                                  ├─ Accessibility service: UI tree, taps, swipes, text, screenshots
                                                  └─ Shizuku shell (adb-level): install, logcat, am/pm/dumpsys, tests
```

Apache-2.0. Dependencies are Apache-2.0 or MIT (see `NOTICE`).

> ⚠️ **Use a dedicated device.** Anyone holding the token can control the phone at adb level. Don't sign in to personal accounts, don't keep a SIM with billing in it, and don't install banking apps on it.

---

## 1. Get the APK

- **From CI:** open GitHub → Actions → latest `build` run → download the `balearic-apk` artifact, unzip it on the phone, and install `app-release.apk`. Pushing a `v*` tag also attaches the APK to a GitHub Release.
- Every build is signed with the same public test key (`app/public-signing.jks`), so new builds install as updates and keep your setup. The key is deliberately public; don't use it to sign anything you publish.
- **Build it yourself:** `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`

## 2. One-time phone setup (about 10 minutes, Android 11+; tested target is Android 14)

1. **Factory-reset** the phone if it has personal data on it. Skip the Google account, or use a throwaway one.
2. **Turn on developer options:** Settings → About phone → tap *Build number* 7 times. Then in Settings → System → Developer options, turn on **Wireless debugging**.
3. **Install [Tailscale](https://play.google.com/store/apps/details?id=com.tailscale.ipn)** and sign in to your tailnet. Then go to Settings → Network → VPN → Tailscale → turn on **Always-on VPN**.
4. **Install [Shizuku](https://github.com/RikkaApps/Shizuku/releases)** (Apache-2.0) and start it with *Pairing / Wireless debugging*. Follow its on-screen steps; it pairs with the phone itself, so no computer is needed.
   - In Shizuku's settings, turn on **Start on boot (wireless debugging)** so it comes back after reboots.
5. **Install Balearic** (enable "Install unknown apps" for your browser or file manager when Android asks), then open it and tap the buttons in order:
   1. **Start server**: allow notifications.
   2. **Authorize in Shizuku**: tap *Allow*.
   3. **Auto-setup**: grants Balearic the permissions it needs, enables its accessibility service, keeps the screen awake while charging, and exempts it from battery optimisation.

   If Auto-setup can't enable accessibility, enable it manually: Settings → Accessibility → Balearic. If the toggle is greyed out, go to App info → Balearic → ⋮ → *Allow restricted settings* and try again.
6. Remove the screen lock (Settings → Security → Screen lock → None), and leave the phone **plugged in**.

All four status lines in the app should now show ✓.

## 3. Connect an agent

The app has copy buttons for every snippet below, with your IP and token already filled in.

**Claude Code (on a PC that's on your tailnet):**
```bash
claude mcp add --transport http balearic http://100.x.y.z:8765/mcp --header "Authorization: Bearer <token>"
```

**Claude Desktop / Cursor / any MCP client that takes JSON config:**
```json
{ "mcpServers": { "balearic": { "type": "http", "url": "http://100.x.y.z:8765/mcp",
    "headers": { "Authorization": "Bearer <token>" } } } }
```
For clients that only support stdio:
```json
{ "mcpServers": { "balearic": { "command": "python3", "args": ["/path/to/tools/balearic.py", "mcp"],
    "env": { "BALEARIC_URL": "http://100.x.y.z:8765", "BALEARIC_TOKEN": "<token>" } } } }
```

**ChatGPT / OpenAI Agents / Gemini CLI:** add it as a remote MCP server using the same URL and header. Anything without MCP can use plain REST:
```bash
curl -H "Authorization: Bearer $T" http://100.x.y.z:8765/api/tools                      # list tools
curl -H "Authorization: Bearer $T" -d '{}' http://100.x.y.z:8765/api/tools/ui_tree      # call a tool
```

**Cloud agents (Claude Code on the web, Codex cloud, CI):** the container has to join your tailnet first.
```bash
export TS_AUTHKEY=tskey-auth-...        # Tailscale admin → Settings → Keys → reusable + ephemeral
source tools/cloud-tailscale.sh          # userspace Tailscale, sets BALEARIC_PROXY
export BALEARIC_URL=http://100.x.y.z:8765 BALEARIC_TOKEN=<token>
python3 tools/balearic.py tree
```
The cloud environment's network allowlist must include `pkgs.tailscale.com`, `controlplane.tailscale.com`, `login.tailscale.com`, and the `derpN.tailscale.com` relays. If MCP over HTTP can't use the proxy, register `python3 tools/balearic.py mcp` as a stdio MCP server instead; it honours `BALEARIC_PROXY`.

## 4. The agent CLI (`tools/balearic.py`, Python standard library only)

```bash
alias balearic="python3 $PWD/tools/balearic.py"   # Windows: doskey balearic=python %CD%\tools\balearic.py $*
balearic install app/build/outputs/apk/debug/app-debug.apk --launch
balearic tree                      # what's on screen
balearic tap 12                    # tap element [12]
balearic screenshot shot.jpg --grid
balearic logs com.example.app
balearic crashes com.example.app
balearic call type_text '{"text":"hello","submit":true}'
balearic push local.db /sdcard/Download/local.db
balearic pull /sdcard/Download/report.txt report.txt
balearic audit
```

## Tools

| Tier | Tools |
|---|---|
| **Observe** | `device_info`, `screenshot`, `ui_tree`, `find`, `current_app`, `wait_for` |
| **Interact** | `tap`, `long_press`, `swipe`, `scroll`, `type_text`, `key`, `launch_app`, `force_stop`, `open_url`, `rotate`, `list_packages` |
| **Install** | `install_apk`, `uninstall`, `clear_data`, `grant_permission`, `logcat`, `get_crashes`, `perf`, `run_instrumentation`, `run_monkey`, `animations`, `read_file` |
| **Full** | `shell`, `setup` |

Action tools return the updated UI tree by default (`observe: tree|screenshot|both|none`), so an agent needs about one call per step.

HTTP endpoints:

| Endpoint | Purpose |
|---|---|
| `POST /mcp` | MCP over Streamable HTTP; responses are JSON and the server is stateless |
| `GET /api/tools` | List the available tools |
| `POST /api/tools/{name}` | Call a tool |
| `PUT /api/upload?install=1&launch=1` | Upload a file; optionally install and launch it |
| `PUT /api/upload?dest=/sdcard/x` | Upload a file to a path on the phone |
| `GET /api/files?path=` | Download a file from the phone |
| `GET /api/audit` | Recent tool-call log |

## Safety controls

- **Protect my files** (on by default): agents can only read and write files under `/sdcard/Balearic`, `/data/local/tmp`, or a debug app's own data. They can only uninstall, wipe or stress-test apps that an agent installed or that are debug builds. The raw `shell` tool is switched off. This does **not** stop an agent from opening your Gallery or Files app and tapping *Delete*; it keeps agents honest, it doesn't make them harmless.
- **Tailscale-only** (on by default): only connections from `100.64.0.0/10` and localhost are accepted.
- **Bearer token** on every endpoint, compared in constant time. *Regenerate token* disconnects every agent.
- **Permission tier** selector: each tool above the chosen tier is hidden and refused.
- **Kill switch**: the *STOP* button in the notification (or in the app) shuts the server down, and it stays off, even across reboots, until you tap *Start server*.
- **Audit log**: every call and every rejected request is recorded, viewable in the app and at `/api/audit`.

## Reliability features (unattended use)

- The foreground service holds wake and Wi-Fi locks, restarts itself (`START_STICKY`) and starts on boot.
- A watchdog checks every 30 s, re-enables the accessibility service if Android turned it off, and restarts the server.
- At boot, Balearic turns wireless debugging back on so Shizuku's *start on boot* can bring the shell back.
- Screenshots and taps wake the screen first. Install falls back to the system installer dialog (which the agent can tap through) if Shizuku is down.

## Limitations

- **After a reboot, if Shizuku's start-on-boot fails** (for example because the phone isn't on Wi-Fi), shell-level tools return a clear error until you restart Shizuku by hand. Observe and Interact tools keep working through accessibility.
- **Secure windows** (`FLAG_SECURE`, DRM video) screenshot as black or fail. That's Android policy.
- **Games, canvases and some WebViews** expose no accessibility tree. Agents should use `screenshot` with `grid=true` and tap by coordinates.
- **One phone serves one agent at a time.** Agents running in parallel will fight over the screen.

## Repository layout

```
app/                 Android app (Kotlin, minSdk 30, targetSdk 34)
  …/a11y/            accessibility service + compact UI-tree serializer
  …/shell/           Shizuku user service (runs as shell uid) + client
  …/tools/           tool definitions, installer, device helpers
  …/server/          Ktor HTTP server, MCP JSON-RPC handler
tools/balearic.py    agent-side CLI + stdio MCP bridge
tools/cloud-tailscale.sh   joins a cloud container to your tailnet
docs/AGENT_GUIDE.md  paste into your app repos' CLAUDE.md / AGENTS.md
```

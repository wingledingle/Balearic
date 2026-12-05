# Changelog

## 0.2.0
- New app interface (Material 3): first-run risk screen, status dashboard with a setup checklist, Connect tab with ready-made configs for Claude Code, Codex, OpenCode and other MCP clients, Activity log, Settings with confirmations for risky changes.
- *Protect my files* mode, on by default: sandboxed file access, owner's apps protected, raw shell off.
- One agent at a time on the screen; 1 GB upload limit.
- Agents are warned that on-screen text is untrusted (prompt injection).
- Kill switch persists across app restarts and reboots.
- Security fixes: tier checks on upload/download, quoting for instrumentation args and logcat level.
- Reliability: server starts off the main thread, Shizuku reconnects, watchdog re-enables wireless debugging, uploads are pruned.
- Unit tests, CLI tests, and an Android 14 emulator end-to-end test in CI.
- All builds share one public signing key so updates install over each other.

## 0.1.0
- First version: MCP + REST server, accessibility control, Shizuku shell tools, Tailscale-only access, token auth, permission tiers, audit log, CLI and MCP bridge.

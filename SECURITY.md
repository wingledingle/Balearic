# Security

Balearic deliberately gives software agents control of a phone. This page describes what protects you and what doesn't.

## Protections
| Layer | Default | What it does |
|---|---|---|
| Tailscale-only | On | Rejects connections that don't come from your tailnet (100.64.0.0/10) or localhost. |
| Bearer token | Always | 192-bit random token, constant-time comparison, regenerate any time. |
| Permission tiers | Full | Observe → Interact → Install & debug → Full. Tools above the tier are hidden and refused, and so are file endpoints below *Install & debug*. |
| Protect my files | On | File access limited to `/sdcard/Balearic`, `/data/local/tmp` and debug apps' own data; uninstall, wipe and monkey limited to agent-installed or debug apps; raw shell off. |
| Kill switch | — | Notification and in-app Stop. Stays stopped across restarts until you start it. |
| Audit log | Always | Every tool call and every rejected request, in the app and at `/api/audit`. |

## Known limits
- **Screen access is total.** An agent can read anything shown on screen and tap anything, including in your other apps. File protection doesn't stop an agent from deleting a photo through the Gallery's own Delete button.
- **Prompt injection.** Agents read text from screens, logs and web pages. Hostile text can try to steer them. Agents are told to treat it as untrusted, but no model obeys that reliably.
- **No screen lock** is needed for unattended use, and that means anyone holding the phone can use it.
- **Plain HTTP inside Tailscale.** Traffic is encrypted by Tailscale (WireGuard). If you turn off *Tailscale connections only*, the token crosses your Wi-Fi unencrypted.
- **Public signing key.** `app/public-signing.jks` is public on purpose, so builds update each other. It does not authenticate who built an APK; only install builds you made or got from this repository's CI.

## Reporting
Open a GitHub issue for anything that isn't sensitive. For a vulnerability, contact the repository owner privately first.

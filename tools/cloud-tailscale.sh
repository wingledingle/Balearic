#!/usr/bin/env bash
# Join a cloud/CI container to your tailnet (userspace mode, no root/TUN needed)
# so an agent running there can reach the Balearic phone.
#
#   export TS_AUTHKEY=tskey-auth-...   # Tailscale admin > Settings > Keys: reusable + ephemeral
#   source tools/cloud-tailscale.sh    # sets BALEARIC_PROXY for tools/balearic.py
#
# Then use tools/balearic.py (it routes through BALEARIC_PROXY).
# The container's network policy must allow *.tailscale.com (control plane, DERP relays)
# and pkgs.tailscale.com (download).
set -eo pipefail
: "${TS_AUTHKEY:?Set TS_AUTHKEY to a reusable, ephemeral Tailscale auth key}"
DIR="${TS_DIR:-$HOME/.balearic-ts}"
mkdir -p "$DIR"

TSD=$(command -v tailscaled || true); TS=$(command -v tailscale || true)
if [ -z "$TSD" ] || [ -z "$TS" ]; then
  if [ ! -x "$DIR/tailscaled" ]; then
    case "$(uname -m)" in x86_64) A=amd64 ;; aarch64|arm64) A=arm64 ;; *) echo "unsupported arch"; return 1 2>/dev/null || exit 1 ;; esac
    V=$(curl -fsSL "https://pkgs.tailscale.com/stable/?mode=json" | python3 -c 'import json,sys;print(json.load(sys.stdin)["TarballsVersion"])')
    curl -fsSL "https://pkgs.tailscale.com/stable/tailscale_${V}_${A}.tgz" | tar xz -C "$DIR" --strip-components=1
  fi
  TSD="$DIR/tailscaled"; TS="$DIR/tailscale"
fi

# Sandboxes with a TLS-intercepting egress proxy: trust its CA.
[ -f /root/.ccr/ca-bundle.crt ] && export SSL_CERT_FILE=/root/.ccr/ca-bundle.crt

SOCK="$DIR/tailscaled.sock"
if ! "$TS" --socket="$SOCK" status >/dev/null 2>&1; then
  nohup "$TSD" --tun=userspace-networking --state="$DIR/tailscaled.state" --socket="$SOCK" \
    --outbound-http-proxy-listen=127.0.0.1:1055 --socks5-server=127.0.0.1:1056 >"$DIR/tailscaled.log" 2>&1 &
  for _ in $(seq 1 20); do [ -S "$SOCK" ] && break; sleep 0.5; done
fi
"$TS" --socket="$SOCK" up --authkey="$TS_AUTHKEY" --hostname="balearic-agent" --accept-dns=false --timeout=60s
"$TS" --socket="$SOCK" status | head -5
export BALEARIC_PROXY=http://127.0.0.1:1055
echo "BALEARIC_PROXY=$BALEARIC_PROXY (tailnet reachable through it)"

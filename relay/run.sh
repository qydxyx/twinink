#!/usr/bin/env bash
# Start the Twinink local WebSocket relay (default port 8787).
set -euo pipefail
cd "$(dirname "$0")"

if ! command -v node >/dev/null 2>&1; then
  echo "需要 Node.js 18 或更高版本。请先安装 Node.js。" >&2
  exit 1
fi

if [ ! -d node_modules/ws ]; then
  echo "正在安装依赖（ws）…"
  npm install
fi

export PORT="${PORT:-8787}"
exec node server.mjs "$@"

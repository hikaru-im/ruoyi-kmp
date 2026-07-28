#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
node_bin="${NODE_BIN:-$(command -v node 2>/dev/null || true)}"
if [[ -z "${node_bin}" ]]; then
  echo "node is required; install it or set NODE_BIN." >&2
  exit 2
fi

exec "${node_bin}" "${repo_root}/tools/database-gate.mjs" "$@"

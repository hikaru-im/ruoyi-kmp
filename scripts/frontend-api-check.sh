#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
"${repo_root}/scripts/migration-gate.sh" --only=frontend

mise_bin="${MISE_BIN:-$(command -v mise 2>/dev/null || true)}"
if [[ -z "${mise_bin}" && -x "${HOME}/.local/bin/mise" ]]; then
  mise_bin="${HOME}/.local/bin/mise"
fi
if [[ -z "${mise_bin}" ]]; then
  echo "mise is required for the frontend typecheck; install it or set MISE_BIN." >&2
  exit 2
fi
cd "${repo_root}/backend/ui"
exec "${mise_bin}" exec -- pnpm --filter @vben/web-antdv-next typecheck

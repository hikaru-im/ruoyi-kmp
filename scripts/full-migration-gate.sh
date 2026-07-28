#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

run_step() {
  printf '\n==> %s\n' "$1"
  shift
  "$@"
}

cd "${repo_root}"
run_step 'Configuration parity' "${repo_root}/scripts/config-parity.sh"
run_step 'API contract diff' "${repo_root}/scripts/api-contract-diff.sh"
run_step 'Frontend/API check' "${repo_root}/scripts/frontend-api-check.sh"
run_step 'Backend unit tests' "${repo_root}/scripts/backend-unit-test.sh"
run_step 'Database schema and seed check' "${repo_root}/scripts/database-schema-check.sh"
run_step 'KMP target build' "${repo_root}/scripts/kmp-target-build.sh"

if [[ "${MIGRATION_SKIP_API_SMOKE:-false}" == 'true' ]]; then
  echo '==> API smoke skipped (MIGRATION_SKIP_API_SMOKE=true)'
else
  run_step 'Backend runtime smoke' "${repo_root}/scripts/backend-smoke-test.sh"
fi

echo
echo 'Full migration gate passed.'

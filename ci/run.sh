#!/usr/bin/env bash
# GBL-013 US-5 (wave 2) — CI contract for runner-gradle.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

job="${1:-}"
# GBL-014 — publication channel (jitpack default until the Sonatype reset).
channel="${CHANNEL:-central}"
case "$job" in
  fast|test)
    # GBL-002-DIST-EXTRACT — buildSrc removed: the distribution logic now lives in
    # video-kernel (N1) and capsule (N2); the runner only applies the capsule plugin.
    ./gradlew build -PsiteName="${SITE_NAME:-ci}" -Pchannel="$channel" --no-daemon --console=plain
    ;;
  *)
    printf 'unsupported job for runner-gradle: %s\n' "${job:-<none>}" >&2
    printf 'supported: fast | test\n' >&2
    exit 2
    ;;
esac

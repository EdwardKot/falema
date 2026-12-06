#!/usr/bin/env bash
# Local signed Android Release build & GitHub Release publisher (Flow A).
# Zero secrets, local paths, or personal identifiers are stored in this script.
#
# Usage:
#   ./scripts/release_android.sh <versionName> <versionCode> [--notes "Release notes"] [--dry-run]
#
# Required signing configuration (via env vars or git-ignored android/.env.release):
#   FLM_ANDROID_KEYSTORE           Path to release .jks / .keystore file
#   FLM_ANDROID_KEY_ALIAS          Key alias inside keystore
#   KS_PASS                        Keystore password (or omit and provide FLM_ANDROID_KEYCHAIN_SERVICE)
#   FLM_ANDROID_KEYCHAIN_SERVICE   Optional macOS Keychain generic-password service name
#   FLM_ANDROID_KEYCHAIN_ACCOUNT   Optional macOS Keychain account name
#   FLM_GITHUB_REPO                Optional override (default: EdwardKot/falema)

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ANDROID_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
REPO_ROOT="$(cd "$ANDROID_DIR/.." && pwd)"

if [[ $# -lt 2 ]]; then
  echo "Usage: $0 <versionName> <versionCode> [--notes \"...\"] [--dry-run]" >&2
  exit 1
fi

VERSION_NAME="$1"
VERSION_CODE="$2"
shift 2

RELEASE_NOTES=""
DRY_RUN=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --notes)
      RELEASE_NOTES="${2:-}"
      shift 2
      ;;
    --dry-run)
      DRY_RUN=1
      shift
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
  esac
done

# 1. Privacy & secret guard: refuse if local agent docs or secrets are tracked/staged in git
cd "$REPO_ROOT"
LEAKED_FILES="$(
  {
    git ls-files
    git diff --cached --name-only
  } | sort -u | grep -Ei '(^|/)[^/]*(agents|handoff)[^/]*\.md$|\.(jks|keystore|p12|pem|key)$|(^|/)\.env(\.|$)' || true
)"
if [[ -n "$LEAKED_FILES" ]]; then
  echo "ERROR: Refusing to release because sensitive/local files are tracked or staged in git:" >&2
  echo "$LEAKED_FILES" >&2
  exit 1
fi

# 2. Load optional git-ignored android/.env.release
ENV_FILE="$ANDROID_DIR/.env.release"
if [[ -f "$ENV_FILE" ]]; then
  if ! git check-ignore -q "$ENV_FILE"; then
    echo "ERROR: $ENV_FILE is not ignored by .gitignore; refusing to source." >&2
    exit 1
  fi
  # shellcheck disable=SC1090
  source "$ENV_FILE"
fi

GITHUB_REPO="${FLM_GITHUB_REPO:-EdwardKot/falema}"
KEYSTORE_PATH="${FLM_ANDROID_KEYSTORE:-}"
KEY_ALIAS="${FLM_ANDROID_KEY_ALIAS:-}"

if [[ -z "$KEYSTORE_PATH" || -z "$KEY_ALIAS" ]]; then
  echo "ERROR: Set FLM_ANDROID_KEYSTORE and FLM_ANDROID_KEY_ALIAS (via env or git-ignored android/.env.release)." >&2
  exit 1
fi
if [[ ! -f "$KEYSTORE_PATH" ]]; then
  echo "ERROR: Keystore file not found at FLM_ANDROID_KEYSTORE." >&2
  exit 1
fi

# 3. Verify build.gradle.kts version matches requested release
GRADLE_FILE="$ANDROID_DIR/app/build.gradle.kts"
ACTUAL_VER_NAME="$(sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' "$GRADLE_FILE" | head -n1)"
ACTUAL_VER_CODE="$(sed -nE 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*([0-9]+).*/\1/p' "$GRADLE_FILE" | head -n1)"
if [[ "$ACTUAL_VER_NAME" != "$VERSION_NAME" || "$ACTUAL_VER_CODE" != "$VERSION_CODE" ]]; then
  echo "ERROR: app/build.gradle.kts has versionName=$ACTUAL_VER_NAME versionCode=$ACTUAL_VER_CODE, expected $VERSION_NAME ($VERSION_CODE)." >&2
  echo "Please update app/build.gradle.kts and commit before releasing." >&2
  exit 1
fi

# 4. Resolve JDK & Android Build-Tools
if [[ -z "${JAVA_HOME:-}" && -d "/opt/homebrew/opt/openjdk@21" ]]; then
  export JAVA_HOME="/opt/homebrew/opt/openjdk@21"
fi
if [[ -n "${JAVA_HOME:-}" ]]; then
  export PATH="$JAVA_HOME/bin:$PATH"
fi

SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK_DIR" && -f "$ANDROID_DIR/local.properties" ]]; then
  SDK_DIR="$(sed -nE 's/^sdk\.dir=(.*)$/\1/p' "$ANDROID_DIR/local.properties" | head -n1)"
fi
APKSIGNER="$(ls -1 "$SDK_DIR"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -n1 || true)"
if [[ -z "$APKSIGNER" || ! -x "$APKSIGNER" ]]; then
  echo "ERROR: Could not locate apksigner under Android SDK ($SDK_DIR)." >&2
  exit 1
fi

# 5. Fetch signing password silently from macOS Keychain if KS_PASS is not already set
if [[ -z "${KS_PASS:-}" ]]; then
  if [[ -n "${FLM_ANDROID_KEYCHAIN_SERVICE:-}" ]]; then
    if [[ -n "${FLM_ANDROID_KEYCHAIN_ACCOUNT:-}" ]]; then
      KS_PASS="$(security find-generic-password -s "$FLM_ANDROID_KEYCHAIN_SERVICE" -a "$FLM_ANDROID_KEYCHAIN_ACCOUNT" -w)"
    else
      KS_PASS="$(security find-generic-password -s "$FLM_ANDROID_KEYCHAIN_SERVICE" -w)"
    fi
    export KS_PASS
  else
    echo "ERROR: Set KS_PASS or FLM_ANDROID_KEYCHAIN_SERVICE to retrieve the signing password from Keychain." >&2
    exit 1
  fi
fi
trap 'unset KS_PASS' EXIT

# 6. Run JVM unit tests & build Release APK
cd "$ANDROID_DIR"
./gradlew :app:testDebugUnitTest :app:assembleRelease

UNSIGNED_APK="$ANDROID_DIR/app/build/outputs/apk/release/app-release-unsigned.apk"
OUT_DIR="$ANDROID_DIR/app/build/outputs/apk/release"
APK_NAME="FLM-Android-v${VERSION_NAME}.apk"
SIGNED_APK="$OUT_DIR/$APK_NAME"
SHA_FILE="$OUT_DIR/${APK_NAME}.sha256"

# 7. Sign & verify APK
"$APKSIGNER" sign \
  --ks "$KEYSTORE_PATH" \
  --ks-key-alias "$KEY_ALIAS" \
  --ks-pass env:KS_PASS \
  --out "$SIGNED_APK" \
  "$UNSIGNED_APK"

"$APKSIGNER" verify --print-certs "$SIGNED_APK" >/dev/null
unset KS_PASS

# 8. Compute SHA-256 with relative filename only (no local absolute paths)
(
  cd "$OUT_DIR"
  shasum -a 256 "$APK_NAME" > "${APK_NAME}.sha256"
)
SHA_HEX="$(awk '{print $1}' "$SHA_FILE")"
APK_SIZE="$(stat -f%z "$SIGNED_APK" 2>/dev/null || stat -c%s "$SIGNED_APK")"

echo "Built & signed: $SIGNED_APK ($APK_SIZE bytes)"
echo "SHA-256: $SHA_HEX"

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo "Dry-run enabled; skipping GitHub Release upload."
  exit 0
fi

# 9. Publish GitHub Release
command -v gh >/dev/null 2>&1 || { echo "ERROR: GitHub CLI (gh) is required." >&2; exit 1; }
TAG_NAME="android-v${VERSION_NAME}"
BODY_TEXT="${RELEASE_NOTES:-Android 17 平板端 v${VERSION_NAME}（versionCode ${VERSION_CODE}，arm64-v8a）。}

- 架构：\`arm64-v8a\`（Android 15–17，16 KB 页对齐）
- SHA-256：\`${SHA_HEX}\`"

gh release create "$TAG_NAME" \
  "$SIGNED_APK" \
  "$SHA_FILE" \
  --repo "$GITHUB_REPO" \
  --title "Android v${VERSION_NAME}" \
  --notes "$BODY_TEXT"

echo "Published GitHub Release: https://github.com/${GITHUB_REPO}/releases/tag/${TAG_NAME}"

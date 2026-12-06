#!/usr/bin/env bash
# Local macOS Release DMG build & GitHub Release publisher (Flow A).
# Zero secrets, local paths, or personal identifiers are stored in this script.
#
# Usage:
#   ./scripts/release_macos.sh <marketingVersion> <buildNumber> [--notes "Release notes"] [--dry-run]
#
# Optional configuration (via env vars or git-ignored macos/.env.release):
#   FLM_MACOS_SIGN_IDENTITY   Codesign identity (default: "-" ad-hoc)
#   FLM_GITHUB_REPO           Optional override (default: EdwardKot/falema)

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
MACOS_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
REPO_ROOT="$(cd "$MACOS_DIR/.." && pwd)"

if [[ $# -lt 2 ]]; then
  echo "Usage: $0 <marketingVersion> <buildNumber> [--notes \"...\"] [--dry-run]" >&2
  exit 1
fi

VERSION_NAME="$1"
BUILD_NUMBER="$2"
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

# 2. Load optional git-ignored macos/.env.release
ENV_FILE="$MACOS_DIR/.env.release"
if [[ -f "$ENV_FILE" ]]; then
  if ! git check-ignore -q "$ENV_FILE"; then
    echo "ERROR: $ENV_FILE is not ignored by .gitignore; refusing to source." >&2
    exit 1
  fi
  # shellcheck disable=SC1090
  source "$ENV_FILE"
fi

GITHUB_REPO="${FLM_GITHUB_REPO:-EdwardKot/falema}"
SIGN_IDENTITY="${FLM_MACOS_SIGN_IDENTITY:--}"

# 3. Verify App.xcconfig matches requested version
XCCONFIG="$MACOS_DIR/App/App.xcconfig"
ACTUAL_VER="$(sed -nE 's/^MARKETING_VERSION[[:space:]]*=[[:space:]]*(.*)$/\1/p' "$XCCONFIG" | tr -d '[:space:]')"
ACTUAL_BUILD="$(sed -nE 's/^CURRENT_PROJECT_VERSION[[:space:]]*=[[:space:]]*(.*)$/\1/p' "$XCCONFIG" | tr -d '[:space:]')"
if [[ "$ACTUAL_VER" != "$VERSION_NAME" || "$ACTUAL_BUILD" != "$BUILD_NUMBER" ]]; then
  echo "ERROR: App/App.xcconfig has MARKETING_VERSION=$ACTUAL_VER CURRENT_PROJECT_VERSION=$ACTUAL_BUILD, expected $VERSION_NAME ($BUILD_NUMBER)." >&2
  echo "Please update App/App.xcconfig and commit before releasing." >&2
  exit 1
fi

# 4. Run Swift tests & Release arm64 build
cd "$MACOS_DIR"
DERIVED_DATA="$MACOS_DIR/.build/Release-${VERSION_NAME}"
rm -rf "$DERIVED_DATA"

xcodebuild \
  -project CollageWorkspace.xcodeproj \
  -scheme CollageWorkspace \
  -destination platform=macOS,arch=arm64 \
  -derivedDataPath "$DERIVED_DATA" \
  -parallel-testing-enabled NO \
  test

xcodebuild \
  -project CollageWorkspace.xcodeproj \
  -scheme CollageWorkspace \
  -configuration Release \
  -destination platform=macOS,arch=arm64 \
  -derivedDataPath "$DERIVED_DATA" \
  build

APP_DISPLAY_NAME="$(sed -nE 's/^APP_DISPLAY_NAME[[:space:]]*=[[:space:]]*(.*)$/\1/p' "$MACOS_DIR/App/Brand.xcconfig" | tr -d '\r')"
APP_PATH="$DERIVED_DATA/Build/Products/Release/${APP_DISPLAY_NAME}.app"
if [[ ! -d "$APP_PATH" ]]; then
  echo "ERROR: Built app bundle not found at $APP_PATH" >&2
  exit 1
fi

# 5. Strip debugging symbols and re-sign cleanly
BINARY_PATH="$APP_PATH/Contents/MacOS/${APP_DISPLAY_NAME}"
strip -S "$BINARY_PATH"
if [[ "$SIGN_IDENTITY" == "-" ]]; then
  codesign --force --deep --sign - --entitlements "$MACOS_DIR/App/App.entitlements" "$APP_PATH"
else
  codesign --force --deep --options runtime --timestamp --sign "$SIGN_IDENTITY" --entitlements "$MACOS_DIR/App/App.entitlements" "$APP_PATH"
fi
codesign --verify --deep --strict "$APP_PATH"

# 6. Package read-only DMG
STAGE_DIR="$(mktemp -d)"
trap 'rm -rf "$STAGE_DIR"' EXIT

cp -R "$APP_PATH" "$STAGE_DIR/"
ln -s /Applications "$STAGE_DIR/Applications"
if [[ -f "$REPO_ROOT/LICENSE" ]]; then
  cp "$REPO_ROOT/LICENSE" "$STAGE_DIR/"
fi

DIST_DIR="$MACOS_DIR/dist"
mkdir -p "$DIST_DIR"
DMG_NAME="FLM-v${VERSION_NAME}.dmg"
DMG_PATH="$DIST_DIR/$DMG_NAME"
SHA_FILE="$DIST_DIR/${DMG_NAME}.sha256"
rm -f "$DMG_PATH" "$SHA_FILE"

hdiutil create \
  -volname "${APP_DISPLAY_NAME} v${VERSION_NAME}" \
  -srcfolder "$STAGE_DIR" \
  -ov \
  -format UDZO \
  "$DMG_PATH" >/dev/null

hdiutil verify "$DMG_PATH" >/dev/null

(
  cd "$DIST_DIR"
  shasum -a 256 "$DMG_NAME" > "${DMG_NAME}.sha256"
)
SHA_HEX="$(awk '{print $1}' "$SHA_FILE")"
DMG_SIZE="$(stat -f%z "$DMG_PATH")"

echo "Built & verified: $DMG_PATH ($DMG_SIZE bytes)"
echo "SHA-256: $SHA_HEX"

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo "Dry-run enabled; skipping GitHub Release upload."
  exit 0
fi

# 7. Publish GitHub Release
command -v gh >/dev/null 2>&1 || { echo "ERROR: GitHub CLI (gh) is required." >&2; exit 1; }
TAG_NAME="macos-v${VERSION_NAME}"
BODY_TEXT="${RELEASE_NOTES:-macOS Apple Silicon 版 v${VERSION_NAME}（构建号 ${BUILD_NUMBER}）。}

- 架构：Apple Silicon（\`arm64\`）
- SHA-256：\`${SHA_HEX}\`"

gh release create "$TAG_NAME" \
  "$DMG_PATH" \
  "$SHA_FILE" \
  --repo "$GITHUB_REPO" \
  --title "macOS v${VERSION_NAME}" \
  --notes "$BODY_TEXT"

echo "Published GitHub Release: https://github.com/${GITHUB_REPO}/releases/tag/${TAG_NAME}"

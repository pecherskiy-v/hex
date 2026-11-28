#!/usr/bin/env bash
# Builds HexInput, Hex's Live typing input method, as a signed .app bundle
# into the directory named by the first argument (Hex.app's
# Contents/Library/Input Methods). Copy it to ~/Library/Input Methods and add
# it under System Settings › Keyboard › Input Sources to use it.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
SRC_DIR="$ROOT_DIR/app/HexInput"
OUT_DIR="${1:?usage: build-hex-input.sh <output directory>}"
BUNDLE_DIR="$OUT_DIR/HexInput.app"
VERSION="${HEX_VERSION:-$(sed -n 's/^version = "\(.*\)"/\1/p' "$ROOT_DIR/Cargo.toml" | head -1)}"
BUILD_NUMBER="${HEX_BUILD_NUMBER:-$(printf '%s\n' "${VERSION%%-*}" | awk -F. '{ print ($1 * 10000) + ($2 * 100) + $3 }')}"

# The test build installs beside the released one, under its own bundle and
# input source ID, and talks to the test build's socket folder.
if [ "${HEX_TEST_BUILD:-0}" = 1 ]; then
    bundle_id=anomaly.hex.test.input
    connection=HexInput_Test_Connection
else
    bundle_id=anomaly.hex.input
    connection=HexInput_Connection
fi

rm -rf "$BUNDLE_DIR"
mkdir -p "$BUNDLE_DIR/Contents/MacOS"
cp "$SRC_DIR/Info.plist" "$BUNDLE_DIR/Contents/Info.plist"
# The test build's input source ID also names the input mode inside
# ComponentInputModeDict, and a dictionary key cannot be set by PlistBuddy,
# so every occurrence is rewritten at once.
if [ "$bundle_id" != anomaly.hex.input ]; then
    sed -i '' "s/anomaly\.hex\.input/$bundle_id/g" "$BUNDLE_DIR/Contents/Info.plist"
fi
/usr/libexec/PlistBuddy -c "Set :CFBundleShortVersionString $VERSION" "$BUNDLE_DIR/Contents/Info.plist"
/usr/libexec/PlistBuddy -c "Set :CFBundleVersion $BUILD_NUMBER" "$BUNDLE_DIR/Contents/Info.plist"
/usr/libexec/PlistBuddy -c "Set :CFBundleIdentifier $bundle_id" "$BUNDLE_DIR/Contents/Info.plist"
/usr/libexec/PlistBuddy -c "Set :tsInputSourceID $bundle_id" "$BUNDLE_DIR/Contents/Info.plist"
/usr/libexec/PlistBuddy -c "Set :InputMethodConnectionName $connection" "$BUNDLE_DIR/Contents/Info.plist"

arch="$(uname -m)"
case "$arch" in
    arm64) target=arm64-apple-macosx15.0 ;;
    *) target=x86_64-apple-macosx15.0 ;;
esac
xcrun swiftc \
    -O \
    -sdk "$(xcrun --sdk macosx --show-sdk-path)" \
    -target "$target" \
    -framework InputMethodKit \
    -framework Foundation \
    "$SRC_DIR/main.swift" \
    -o "$BUNDLE_DIR/Contents/MacOS/HexInput"

SIGN_ID="${HEX_CODESIGN_IDENTITY:-}"
if [[ -z "$SIGN_ID" && -n "${HEX_TEAM_ID:-}" ]]; then
    SIGN_ID="$(security find-identity -v -p codesigning | awk -F'"' -v team="$HEX_TEAM_ID" '$2 ~ "^Developer ID Application: .*\\(" team "\\)$" { print $2; exit }')"
fi
if [ -n "$SIGN_ID" ]; then
    codesign --force --options runtime --timestamp --sign "$SIGN_ID" "$BUNDLE_DIR"
else
    codesign --force --sign - "$BUNDLE_DIR"
fi

echo "Built $BUNDLE_DIR (v$VERSION)"

#!/usr/bin/env bash
# Builds HexInput, Hex's Live typing input method, as a signed .app bundle
# into the directory named by the first argument (Hex.app's
# Contents/Library/Input Methods). Copy it to ~/Library/Input Methods and add
# "Hex" from the Russian list under System Settings › Keyboard › Input
# Sources: it appears there at once, without logging out.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
SRC_DIR="$ROOT_DIR/app/HexInput"
OUT_DIR="${1:?usage: build-hex-input.sh <output directory>}"
BUNDLE_DIR="$OUT_DIR/HexInput.app"
VERSION="${HEX_VERSION:-$(sed -n 's/^version = "\(.*\)"/\1/p' "$ROOT_DIR/Cargo.toml" | head -1)}"
BUILD_NUMBER="${HEX_BUILD_NUMBER:-$(printf '%s\n' "${VERSION%%-*}" | awk -F. '{ print ($1 * 10000) + ($2 * 100) + $3 }')}"
PLIST="$BUNDLE_DIR/Contents/Info.plist"
RESOURCES="$BUNDLE_DIR/Contents/Resources"

# The bundle ID is the TIS component ID and the identity the code is signed
# with. macOS lists an input method only under an ID with an ".inputmethod."
# component, so the test build keeps that too, under its own name: it
# installs beside the released HexInput with its own input mode (the bundle
# ID plus .dictation) and connection name, and talks to the test build's
# socket folder. src/macos_live_typing/ipc.rs and main.swift carry the same
# two IDs.
bundle_id=anomaly.inputmethod.Hex
if [ "${HEX_TEST_BUILD:-0}" = 1 ]; then
    bundle_id=anomaly.inputmethod.HexTest
fi
mode_id="$bundle_id.dictation"
connection="${bundle_id}_Connection"

rm -rf "$BUNDLE_DIR"
mkdir -p "$BUNDLE_DIR/Contents/MacOS" "$RESOURCES"
cp "$SRC_DIR/Info.plist" "$PLIST"
# The names every list shows ("Hex"), looked up by the component ID and the
# mode ID. Copied before signing, which seals the resources.
cp -R "$SRC_DIR/en.lproj" "$SRC_DIR/ru.lproj" "$RESOURCES/"
if [ "$bundle_id" != anomaly.inputmethod.Hex ]; then
    # One rewrite of the shipping component ID renames everything derived
    # from it: the bundle ID, tsInputSourceID, the connection name, and the
    # input mode, whose dictionary key PlistBuddy cannot set. Each of those
    # contains the component ID exactly once, and sed never rescans what it
    # wrote, so this cannot turn HexTest into HexTestTest the way a second,
    # overlapping pattern would.
    sed -i '' "s/anomaly\.inputmethod\.Hex/$bundle_id/g" \
        "$PLIST" \
        "$RESOURCES/en.lproj/InfoPlist.strings" \
        "$RESOURCES/ru.lproj/InfoPlist.strings"
fi
/usr/libexec/PlistBuddy -c "Set :CFBundleShortVersionString $VERSION" "$PLIST"
/usr/libexec/PlistBuddy -c "Set :CFBundleVersion $BUILD_NUMBER" "$PLIST"

# What Hex looks up and selects must be what the bundle carries
# (src/macos_live_typing/ipc.rs), so the rewrite above is checked, not
# trusted: the component, the mode's ID, the visible-mode list, and the
# connection name in the plist, and the mode's name in both languages.
expect() { # <PlistBuddy path> <value>
    local actual
    actual="$(/usr/libexec/PlistBuddy -c "Print :$1" "$PLIST")"
    if [ "$actual" != "$2" ]; then
        echo "build-hex-input.sh: Info.plist has $1 = $actual, expected $2" >&2
        exit 1
    fi
}
expect CFBundleIdentifier "$bundle_id"
expect tsInputSourceID "$bundle_id"
expect InputMethodConnectionName "$connection"
expect "ComponentInputModeDict:tsInputModeListKey:$mode_id:TISInputSourceID" "$mode_id"
expect "ComponentInputModeDict:tsVisibleInputModeOrderedArrayKey:0" "$mode_id"
for strings in "$RESOURCES/en.lproj/InfoPlist.strings" "$RESOURCES/ru.lproj/InfoPlist.strings"; do
    plutil -lint "$strings" >&2
    grep -qF "\"$mode_id\" = \"Hex\";" "$strings" || {
        echo "build-hex-input.sh: $strings does not name the mode $mode_id" >&2
        exit 1
    }
done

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

#!/usr/bin/env bash
# Builds HexInput, Hex's Live typing input method, as a signed .app bundle
# into the directory named by the first argument (Hex.app's
# Contents/Library/Input Methods). Copy it to ~/Library/Input Methods —
# Labs › Live typing's Set up button, or `hex labs setup-input-method`, does
# that and enables both modes — then add "Hex — Русский" from the Russian
# list and "Hex — English" from the English list under System Settings ›
# Keyboard › Input Sources (on macOS 27 that list showed them only after
# logging out and in). The two modes type with the layouts the bundle
# carries itself, so nothing else needs installing.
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
# installs beside the released HexInput with its own input modes (the bundle
# ID plus .ru and .en), its own private layouts, its own connection name, and
# talks to the test build's socket folder. src/macos_live_typing/ipc.rs and
# main.swift carry the same two IDs.
bundle_id=anomaly.inputmethod.Hex
if [ "${HEX_TEST_BUILD:-0}" = 1 ]; then
    bundle_id=anomaly.inputmethod.HexTest
fi
mode_ru="$bundle_id.ru"
mode_en="$bundle_id.en"
connection="${bundle_id}_Connection"

rm -rf "$BUNDLE_DIR"
mkdir -p "$BUNDLE_DIR/Contents/MacOS" "$RESOURCES"
cp "$SRC_DIR/Info.plist" "$PLIST"
# The names every list shows ("Hex", "Hex — Русский", "Hex — Английский" in
# Russian, "Hex — Russian", "Hex — English" in English), looked up by the
# component ID and the mode IDs. Copied before signing, which seals the
# resources.
cp -R "$SRC_DIR/en.lproj" "$SRC_DIR/ru.lproj" "$RESOURCES/"
# The two private keyboard layouts the modes type with, their menu bar
# icons, and Strata Markdown's licence (THIRD_PARTY_NOTICES.md names it).
cp "$SRC_DIR/layouts/HexRussian.keylayout" "$SRC_DIR/layouts/HexEnglish.keylayout" \
    "$SRC_DIR/layouts/HexRussian.icns" "$SRC_DIR/layouts/HexEnglish.icns" \
    "$SRC_DIR/layouts/Strata-Markdown-LICENSE.txt" "$RESOURCES/"
if [ "$bundle_id" != anomaly.inputmethod.Hex ]; then
    # One rewrite of the shipping component ID renames everything derived
    # from it: the bundle ID, tsInputSourceID, the connection name, the
    # input modes' IDs and the private layouts' IDs, whose dictionary keys
    # PlistBuddy cannot set. Each of those contains the component ID exactly
    # once, and sed never rescans what it wrote, so this cannot turn HexTest
    # into HexTestTest the way a second, overlapping pattern would.
    sed -i '' "s/anomaly\.inputmethod\.Hex/$bundle_id/g" \
        "$PLIST" \
        "$RESOURCES/en.lproj/InfoPlist.strings" \
        "$RESOURCES/ru.lproj/InfoPlist.strings"
fi
/usr/libexec/PlistBuddy -c "Set :CFBundleShortVersionString $VERSION" "$PLIST"
/usr/libexec/PlistBuddy -c "Set :CFBundleVersion $BUILD_NUMBER" "$PLIST"

# What Hex looks up and selects must be what the bundle carries
# (src/macos_live_typing/ipc.rs), so the rewrite above is checked, not
# trusted: the component, both modes' IDs, the visible-mode list, the
# connection name, and the private layouts' IDs in the plist, and each
# mode's name in both languages.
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
for mode in "$mode_ru" "$mode_en"; do
    suffix="${mode##*.}"
    expect "ComponentInputModeDict:tsInputModeListKey:$mode:TISInputSourceID" "$mode"
    expect "ComponentInputModeDict:tsInputModeListKey:$mode:tsInputModeMenuIconFileKey" "Hex$( [ "$suffix" = ru ] && echo Russian || echo English).icns"
    expect "KLInfo_Hex$( [ "$suffix" = ru ] && echo Russian || echo English):TISInputSourceID" "$bundle_id.keylayout.$suffix"
done
expect "ComponentInputModeDict:tsVisibleInputModeOrderedArrayKey:0" "$mode_ru"
expect "ComponentInputModeDict:tsVisibleInputModeOrderedArrayKey:1" "$mode_en"
expect_names() { # <InfoPlist.strings> <Russian mode's name> <English mode's name>
    plutil -lint "$1" >&2
    grep -qF "\"$mode_ru\" = \"$2\";" "$1" || {
        echo "build-hex-input.sh: $1 does not name the mode $mode_ru \"$2\"" >&2
        exit 1
    }
    grep -qF "\"$mode_en\" = \"$3\";" "$1" || {
        echo "build-hex-input.sh: $1 does not name the mode $mode_en \"$3\"" >&2
        exit 1
    }
}
expect_names "$RESOURCES/ru.lproj/InfoPlist.strings" "Hex — Русский" "Hex — Английский"
expect_names "$RESOURCES/en.lproj/InfoPlist.strings" "Hex — Russian" "Hex — English"

# Each private layout is the one its mode names (main.swift asks the client
# for it by that name), and its icon sits beside it.
for name in HexRussian HexEnglish; do
    grep -q "<keyboard .* name=\"$name\"" "$RESOURCES/$name.keylayout" || {
        echo "build-hex-input.sh: $name.keylayout does not name its keyboard $name" >&2
        exit 1
    }
    [ -s "$RESOURCES/$name.icns" ] || {
        echo "build-hex-input.sh: $name.icns is missing" >&2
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
    -framework Carbon \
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

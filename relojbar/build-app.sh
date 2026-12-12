#!/bin/bash
# Builds the release binary and assembles build/Reloj.app (ad-hoc signed).
set -euo pipefail
cd "$(dirname "$0")"
# Source paths end up in the binary (#file in assertions); keep them relative so a published
# build does not carry the builder's home folder. The debug map's object paths go with strip.
swift build -c release -Xswiftc -file-prefix-map -Xswiftc "$PWD=."
BIN="$(swift build -c release --show-bin-path)/Reloj"
APP="build/Reloj.app"
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS"
cp "$BIN" "$APP/Contents/MacOS/Reloj"
strip -S -x "$APP/Contents/MacOS/Reloj"
# grep -a reads the whole file; `strings` skips most of a Mach-O and would miss it.
if LC_ALL=C grep -a -qF "$HOME" "$APP/Contents/MacOS/Reloj"; then
    echo "error: the binary still contains $HOME" >&2
    exit 1
fi
mkdir -p "$APP/Contents/Resources"
cp icon/AppIcon.icns "$APP/Contents/Resources/AppIcon.icns"
cat > "$APP/Contents/Info.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleIdentifier</key><string>dev.caio.reloj</string>
    <key>CFBundleName</key><string>Reloj</string>
    <key>CFBundleDisplayName</key><string>Reloj</string>
    <key>CFBundleExecutable</key><string>Reloj</string>
    <key>CFBundleIconFile</key><string>AppIcon</string>
    <key>CFBundlePackageType</key><string>APPL</string>
    <key>CFBundleShortVersionString</key><string>0.4.0</string>
    <key>CFBundleVersion</key><string>4</string>
    <key>LSMinimumSystemVersion</key><string>14.0</string>
    <key>LSUIElement</key><true/>
    <key>NSHighResolutionCapable</key><true/>
    <key>NSLocalNetworkUsageDescription</key><string>Reloj necesita la red local para encontrar tu reloj por ADB y para que el reloj hable con Claude Code.</string>
    <key>NSAppleEventsUsageDescription</key><string>Reloj abre Terminal para el shell root del reloj.</string>
</dict>
</plist>
PLIST
codesign -s - --force "$APP"
echo "Built: $PWD/$APP"

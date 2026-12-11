#!/bin/bash
# Builds the release binary and assembles build/Reloj.app (ad-hoc signed).
set -euo pipefail
cd "$(dirname "$0")"
swift build -c release
BIN="$(swift build -c release --show-bin-path)/Reloj"
APP="build/Reloj.app"
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS"
cp "$BIN" "$APP/Contents/MacOS/Reloj"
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
    <key>CFBundleShortVersionString</key><string>0.2.0</string>
    <key>CFBundleVersion</key><string>2</string>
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

#!/bin/sh
# Renders specimen.html at 1x (exact watch pixels) and 0.5x (wrist-size approximation).
cd "$(dirname "$0")" || exit 1
C="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
U="file://$(pwd | sed 's/ /%20/g')/specimen.html"
"$C" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=1 --window-size=1120,760 --screenshot=specimen.png "$U" 2>/dev/null
"$C" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=0.5 --window-size=1120,760 --screenshot=specimen-wrist.png "$U" 2>/dev/null
sips -g pixelWidth -g pixelHeight specimen.png specimen-wrist.png | grep -v '^/'

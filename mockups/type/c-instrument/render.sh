#!/bin/sh
# Renders specimen.png (1:1) and specimen-wrist.png (half scale).
cd "$(dirname "$0")" || exit 1
C="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
"$C" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=1 --window-size=1120,760 --screenshot=specimen.png "file://$PWD/specimen.html" 2>/dev/null
"$C" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=0.5 --window-size=1120,760 --screenshot=specimen-wrist.png "file://$PWD/specimen.html" 2>/dev/null

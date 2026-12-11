#!/bin/sh
# Renders specimen.png (1:1) and specimen-wrist.png (half scale).
cd "$(dirname "$0")"
C="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
for s in "1 specimen.png" "0.5 specimen-wrist.png"; do set -- $s
"$C" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=$1 --window-size=1120,760 --screenshot="$PWD/$2" "file://$PWD/specimen.html" >/dev/null 2>&1
done
sips -g pixelWidth -g pixelHeight specimen.png specimen-wrist.png | grep pixel

# Fonts of the Dial style

`src/main/res/font/style_dial_condensed.ttf` is **Roboto Condensed Medium**, the face of every data
row of the dial (the serif and the monospace come from `:core`).

- Source: Roboto, Copyright 2011 Google Inc., licensed under the Apache License, Version 2.0
  (http://www.apache.org/licenses/LICENSE-2.0). The file was cut from the variable
  `Roboto-Regular.ttf` that ships with Android (axes `wght`, `wdth`).
- What was done to it: pinned to `wght=500, wdth=75`, and reduced to Latin (Basic Latin, Latin-1,
  the punctuation the launcher uses). 23 KB instead of 2.3 MB; characters outside that range fall
  back to the system font.

To rebuild it (HarfBuzz 8 or newer):

```
hb-subset Roboto-Regular.ttf \
  --unicodes="U+0020-007E,U+00A0-00FF,U+0131,U+0152-0153,U+2013-2014,U+2018-201D,U+2022,U+2026,U+2032-2033,U+20AC,U+2212,U+2191,U+2193" \
  --variations="wght=500,wdth=75,ital=0" \
  --layout-features="kern,liga,tnum,lnum,pnum,mark,mkmk,ccmp,locl" \
  -o style_dial_condensed.ttf
```

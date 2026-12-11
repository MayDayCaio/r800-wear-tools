# Type system B: "character"

A Clarendon for the time and key words, a hyperlegible sans for everything else, its matching mono for the Terminal style only.
Target: one watch, round AMOLED, 360 x 360 px, density 1.875 (px = sp x 1.875).

Files: `specimen.html` (source), `specimen.png` (1:1), `specimen-wrist.png` (half scale), `render.sh` (re-renders both).

## Families

| Role | Family | File | Size | Axis | Licence |
|---|---|---|---|---|---|
| Display | Besley (indestructible type*) | `fonts/Besley[wght].ttf` | 108,640 B | wght 400-900 | OFL 1.1, `fonts/OFL-Besley.txt` |
| Text and data | Atkinson Hyperlegible Next (Braille Institute) | `fonts/AtkinsonHyperlegibleNext[wght].ttf` | 114,552 B | wght 200-800 | OFL 1.1, `fonts/OFL-AtkinsonHyperlegibleNext.txt` |
| Mono (Terminal only) | Atkinson Hyperlegible Mono | `fonts/AtkinsonHyperlegibleMono[wght].ttf` | 53,960 B | wght 200-800 | OFL 1.1, `fonts/OFL-AtkinsonHyperlegibleMono.txt` |

Total 277,152 B (about 271 KB), well under the 1.5 MB budget.
Source: `raw.githubusercontent.com/google/fonts/main/ofl/{besley,atkinsonhyperlegiblenext,atkinsonhyperlegiblemono}/`.
Verified with `file`, `fc-scan` (all three report `variable=True`, TrueType) and fontTools (fvar, cmap, GSUB read).

Why these:

- **Besley** is a Clarendon: bracketed slab serifs, ball terminals, thick thins. It is the letter of engraved maps and instrument plates, so the star-atlas voice survives without Cormorant's hairlines. Figures are lining by default, `tnum` is available, x-height is 0.52 em.
- **Atkinson Hyperlegible Next** was drawn to keep similar glyphs apart: slashed zero by default, tailed `l`, serifed `I`, open 3/5/6/9. It has `tnum`.
- **Atkinson Hyperlegible Mono** shares the same skeleton, so the Terminal style looks like the same product in another mode.

Coverage checked in all three: `áéíóúñü ÁÉÍÓÚÑÜ ¿¡ · ° % … – — ’ « »`. Missing in all three: arrows (`→ ↑`). Draw arrows as vector icons, never as text.

## Scale

| Role | Family | sp | px | Weight | Tracking | Line height | Features |
|---|---|---|---|---|---|---|---|
| Time | Besley | 52 | 97.5 | 600 (500 in ambient) | -0.01 em | 1.0 | tnum, lnum |
| TimeSmall | Besley | 38 | 71 | 600 | 0 | 1.0 | tnum, lnum |
| Title | Besley | 18 | 34 | 600 | -0.012 em | 1.08 | - |
| TitleSmall | Besley | 16 | 30 | 600 | -0.012 em | 1.08 | - |
| Accent | Besley | 14 | 26 | 500 | 0 | 1.15 | - |
| Body | Atkinson Next | 15 | 28 | 500 | 0 | 1.15 | - |
| AppLabel | Atkinson Next | 16 | 30 | 600 | 0 | 1.05 | - |
| Data | Atkinson Next | 16 | 30 | 600 | 0 | 1.1 | tnum, lnum |
| Label | Atkinson Next | 13 | 24 | 600 | +0.015 em | 1.1 | - |
| MonoTime | Atkinson Mono | 34 | 64 | 700 | 0 | 1.0 | zero |
| Mono | Atkinson Mono | 14 | 26 | 500 | 0 | 1.0 (row pitch 39 px) | zero |

Nothing is below 13 sp (24 px). The previous system ran most text at 10-17 sp.

## Usage rules

- **Time**: the hero in every style where time is the centre (Constelación, Dial, ambient). Always `tnum` so the digits do not jump each minute. Never below weight 500: at 400 the thin strokes of 1, 4 and 7 approach 2 px.
- **TimeSmall**: time when it shares a card with an event (Tarjetas, Atlas). 38 sp is the floor for a time.
- **Title**: the one thing that matters now (next event). One line up to about 18 characters; then two lines, then ellipsis. Sentence case only.
- **TitleSmall**: an event title in a style where Time is already the hero.
- **Accent**: one line per screen at most, in amber. It replaces the old Cormorant italic. There is no italic file: accent is carried by colour and the serif, not by slant.
- **Body**: words that explain a figure ("despejado", "en 50 min", "pasos"). Secondary colour `#c3c8d4`, never darker.
- **Data**: every figure that is not the time. Weight 600, `tnum`. A unit follows in Body.
- **Label**: date line and other short tags. Lowercase or sentence case, never all caps, never below weight 600, never more than about 14 characters.
- **Mono / MonoTime**: Terminal style only. 18 characters per row at the widest rows, 14 at the bottom row; keys are at most 5 characters.
- **Ambient**: Time at weight 500 in `#9c9c9c`, one Body line in `#8a8a8a`. Nothing else.
- **System font scale**: sizes are sp, so they grow with the user setting. The layouts in the specimen are tuned at scale 1.0 and have no slack for 1.15 or more; cap the scale for Time/TimeSmall/Title or reflow.

Compose notes: load each file with `Font(resId, weight = FontWeight(n), variationSettings = FontVariation.Settings(FontVariation.weight(n)))` per weight used (500, 600, 700). `tnum` via `TextStyle(fontFeatureSettings = "tnum, lnum")`. Besley has very tall vertical metrics (ascent 1.25 em, descent 0.425 em): set explicit `lineHeight` and `LineHeightStyle(trim = Both)`, or `includeFontPadding = false`, or the time will sit low and push the layout.

## What each layout lost

1. **Pila de tarjetas**: the battery chip on the date row, the weather icon, the sunset time (`↓ 17:48`) and the third card. Battery moved next to the weather; steps took the third card's place as a plain line. Everything is centred instead of left-aligned, because centred lines follow the round edge and buy about 40 px of width.
2. **Constelación / Dial**: the hour numerals on the ring ("12", "00"), the star field labels, the "62 % · pasos" footer and the "en" of "en 50 min". Date is no longer in spaced capitals.
3. **Terminal**: the prompt path and any header line. Time is the header; five rows; values are shortened ("sprint", not "Revisión de sprint").
4. **Apps**: five rows on screen instead of six or seven; the first and last are reduced and dimmed. Long names wrap to two lines.
5. **Ambient**: everything except time and one line.

## Honest weaknesses

- **Besley is wide.** "Revisión de sprint" (18 characters) at Title fills 320 of 360 px. Real calendar titles are often longer and will wrap or truncate. There is no width axis to fix it. If long titles are common, Title should move to Atkinson Next 700, and Besley stays for time only.
- **Besley is not monoline.** It is low contrast for a serif, but the thin strokes at Accent size (26 px, weight 500) are roughly 1.5-2 px. In amber on black in sunlight this is the first line that will fail. Raising it to 600 is the cheap fix.
- **No italic.** The old italic line lost its slant. A Besley italic exists but would be a fourth file.
- **Ambient is a grey fill, not an outline.** A true outline of a Clarendon at 2 px would close up the counters of 6, 8 and 9. Grey fill lights more pixels than an outline would; burn-in shifting is still needed.
- **Besley hinting is unverified on device.** Android does not hint, so this is mostly moot, but the thin joins of 4 and 7 should be checked on the real panel (PenTile subpixels soften 2 px strokes).
- **The slashed zero in Data** makes "17:30" and "50" busier. It is the price of an unmistakable 0/O. Besley's time zero is plain, so the two zeros differ on the same card.
- **Label at 13 sp is still the weakest thing.** It reads in the half-scale render, but it sits at the top edge of the circle, the worst spot for glare.
- **Variable fonts on this port.** API 30 supports `FontVariation`, but the watch runs an unofficial Wear OS port. If the axis is ignored, Atkinson Mono falls back to its default instance, which is ExtraLight (200): unreadable. Check first; if it fails, ship static instances cut with fontTools.
- **The half-scale render is only a proxy.** It was judged on a desktop monitor, not at arm's length in sunlight.
- `impeccable taste` could not be consulted (it asks for `impeccable login`), so its typography guidance is not reflected here. `impeccable context` and PRODUCT.md were read and applied.

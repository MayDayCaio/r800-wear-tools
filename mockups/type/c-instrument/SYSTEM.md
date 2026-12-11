# C · Instrument — type system for the R800 launcher

Two variable fonts, both light-on-black, both sturdy at every size used.
Specimen: `specimen.html` → `specimen.png` (1:1, 360 px circles) and `specimen-wrist.png` (half scale). Re-render with `sh render.sh`.

## Families and files

| Role | Family | File | Axes | Size | Licence | Source |
|---|---|---|---|---|---|---|
| Time, titles, running words | Saira (Omnibus-Type) | `fonts/Saira-wdth-wght.ttf` | wght 100–900, wdth 50–125 | 483,700 B | SIL OFL 1.1 (`fonts/OFL-Saira.txt`) | `raw.githubusercontent.com/google/fonts/main/ofl/saira/Saira[wdth,wght].ttf` |
| Data, figures in text, labels | Martian Mono (Evil Martians) | `fonts/MartianMono-wdth-wght.ttf` | wght 100–800, wdth 75–112.5 | 148,460 B | SIL OFL 1.1 (`fonts/OFL-MartianMono.txt`) | `raw.githubusercontent.com/google/fonts/main/ofl/martianmono/MartianMono[wdth,wght].ttf` |

Total 632,160 B (0.63 MB). Both verified with `file` (TrueType) and `fc-scan`/`fc-query` (named instances listed). python fontTools is not installed, so no table-level inspection and no subsetting was done.

Why these two:
- **Saira at wdth 75, wght 600** is the numeric display face: squared, open counters, flagged 1, flat-topped 7, open 6/9, strokes about 12 px thick at Time size. Condensed width is what lets "16:40" reach 135 px tall inside a 360 px circle. It has a real `tnum` feature (measured: every figure 0.49 em at wdth 75), but figures are **proportional by default**, so `tnum` must be switched on.
- **Martian Mono at wdth 75** is the instrument voice: very large x-height, heavy even at Medium, slashed zero, serifed `I`, hooked `l`, flagged `1`. At wdth 75 its advance is 0.60 em (0.70 em at wdth 100), which is the difference between 17 and 14 characters per line on this screen.
- Saira also carries Title and Body, because a mono face cannot fit "Configuración del sistema" or "Revisión de sprint" at 18 sp. This makes the system semi-mono: words in Saira, anything you compare or count in Martian Mono.

## Scale (1 sp = 1.875 px on this watch)

| Role | Family | sp | px | wght | wdth | Tracking | Line height | Features |
|---|---|---|---|---|---|---|---|---|
| Time | Saira | 72 | 135 | 600 | 75 | 0 | 0.82 (111 px) | `tnum`, `lnum` |
| TimeSmall | Saira | 48 | 90 | 600 | 75 | 0 | 0.82 (74 px) | `tnum`, `lnum` |
| Title | Saira | 18 | 34 | 600 | 87.5 | +0.005 em | 38 px | — |
| Body | Saira | 15 | 28 | 500 | 87.5 | +0.01 em | 32 px (30 px when wrapped) | — |
| Data | Martian Mono | 14 | 26 | 500 (700 for the row that is "now") | 75 | 0 | 32 px | mono by design |
| Label | Martian Mono | 13 | 24.4 | 600 | 75 | 0 | 28 px | lowercase only |
| Time (ambient) | Saira | 72 | 135 | 500 | 75 | 0 | 0.82 | outline only, 3 px visible stroke |

Label started at 12 sp / 22.5 px with +0.02 em tracking; at half scale it was the one role that needed effort, so it went to 13 sp with no tracking. 12 sp remains the absolute floor, never the default.

Colours used in the specimen: ink `#fff`, soft `#c9ced6`, label grey `#b3b9c2` (was `#9aa1ab`, too weak at half scale), amber `#ffb02e` for "now", ambient grey `#a2a7ae`.

Character budget per line (centre of the screen, about 300 px usable; less towards top and bottom):
- Data 26 px: 15.6 px per character → 17 characters at the centre, 13 at ±120 px from the centre.
- Label 24.4 px: 14.6 px per character.
- Title 34 px: about 14 px per character average ("Revisión de sprint" = 253 px).
- Time 135 px: "16:40" = 294 px. TimeSmall 90 px: 196 px.

## Usage rules

- **Time**: one per screen, vertically near the centre where the chord is widest. Always `tnum` so minutes do not jitter. Never below TimeSmall. Never tracked.
- **TimeSmall**: when the time shares the screen with a title and a data line (card home).
- **Title**: the one thing that matters now (next event, selected item). One line, max about 20 characters, then ellipsis. White or amber, never grey.
- **Body**: words that are not the headline: app names, weather description. Wraps to two lines at most; never shrinks to fit.
- **Data**: every figure outside the clock, and short key/value text. Units separated by a thin gap ("62 %", "9°"). Weight 700 marks the active row instead of a colour change.
- **Label**: keys, date line, captions. Lowercase, never all caps, max about 10 characters, grey `#b3b9c2` or amber. Nothing readable goes below this.
- **Ambient**: time as an outline (black fill, 3 px grey stroke, wght 500) plus one Data line in the same grey. No amber, no second line.
- Codes or anything where `I`/`l`/`0`/`O` matter go in Martian Mono, never Saira.

Compose notes (API 30): `Font(R.font.saira, variationSettings = FontVariation.Settings(FontVariation.weight(600), FontVariation.width(75f)))`; one `Font` per (weight, width) pair used. `fontFeatureSettings = "tnum"` on Time styles. Resource names must be lowercase (`saira.ttf`, `martian_mono.ttf`). Time's 0.82 line height needs `includeFontPadding = false` and `LineHeightStyle` trim, or the box will be taller than in the specimen.

## What was dropped to make room

| Layout | Kept | Dropped |
|---|---|---|
| 1 · Pila de tarjetas | date, time 90 px, event title, "17:30 · en 50 min", weather + battery in the second card | the steps card text (third card is only an edge; steps are one bezel step away), the sun icon, the sunset time "↓ 17:48", the status dot, the italic weather word, battery in the top row |
| 2 · Constelación / Dial | date, time 135 px, event title in amber, countdown | battery, steps, weather, any ring of complications; the "italic line" became an amber line (no italic file) |
| 3 · Terminal | five rows: hora, fecha, cita, clima, bat | steps row (a sixth row does not fit at 50 px pitch), prompt characters, "Revisión de" (only "sprint" fits beside the hour), any header |
| 4 · Apps | four rows at 84 px pitch, 60 px discs, labels at Body, long label on two lines | a fifth visible row, any secondary text under the label |
| 5 · Ambient | outline time, "17:30 sprint" | date, everything else |

## Honest weaknesses

- **Saira `I` and `l` are identical**, and `0`/`O` differ only in width (see row two of the glyph test). Acceptable for app names and event titles, wrong for codes; that is why Data exists.
- **Saira has no italic in this file.** The italic is a separate 500 KB variable file; adding it would still fit the budget (1.1 MB total) but the system does not need it.
- **Saira is 484 KB for what is mostly digits plus Latin.** Subsetting to Latin + the two used widths would cut it to roughly a fifth; not done here (no fontTools).
- **Mono costs width.** Data lines are capped at 17 characters; "17:30 · en 50 min" is exactly 17. Longer countdowns ("en 1 h 20 min") must be shortened by rule, not by shrinking.
- **Time at 135 px has 11 px of box margin (about 16 px of ink margin) to the round edge** at the top corners of the "1". It works only vertically centred within about ±15 px; a style that pushes the time up must use TimeSmall.
- **The ambient outline is thin by intent** (3 px ≈ 0.25 mm). Readable in the half-scale render, but it is the first thing to check in sunlight; fallback is a solid grey fill at wght 400.
- **Martian Mono's `%` and `°` are heavy and close** at 26 px; "62 %" reads, "°%" side by side is dense.
- **Squared forms can feel cold** on Constelación and Atlas, which were drawn around a serif. This direction replaces their mood, not only their font.
- **Half-scale PNG is an approximation.** It does not model AMOLED bloom (white on black looks bolder on the device, which may make Data 500 → 400 the right call) or the PenTile-style subpixel softness of this 2018 panel.
- `impeccable taste` could not be consulted: it returned "Run impeccable login to sign in with taste access". Only `impeccable context` informed this.

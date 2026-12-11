# TYPE — final type system for the launcher

Target: one watch. Round AMOLED, 360 × 360 px, density 1.875, so **px = sp × 1.875**, 192 dp wide, 1 px = 0.085 mm.

Evidence: `specimen.png` (exact watch pixels, eight circles) and `specimen-wrist.png` (half scale, about wrist size). Rebuild with `./render.sh`. All data in the specimen is synthetic.

## Decision

**Radio Canada for everything, Radio Canada Italic for one accent line, Atkinson Hyperlegible Mono for the Terminal style only.**

- Base is candidate A. The legibility judge ranked it first (8.5 against 6.5 and 5.5), and legibility weighs most.
- Besley (candidate B) is not used. The legibility judge excluded every Besley role: its thin strokes and ball terminals slow the read at wrist scale.
- Saira and Martian Mono (candidate C) are not used: squared figures converge (0/6/8/9) and the mono clots at small sizes.
- Character, the design judge's objection to A, is answered in three ways: a heavier, narrower time (700, width 80); a true italic for the accent line, which restores the annotation voice the current design has; and a Terminal style that keeps its own mono.

Grafted from C: bigger and heavier time, brighter secondary grey, weight 700 for the "now" row, the per-position character budget. Grafted from B: ambient in a solid medium weight with the next event, Data and app labels at 16 sp / 600 in near-white, the font-scale cap, arrows as vector icons.

## Font files

All in `fonts/`. Source: `raw.githubusercontent.com/google/fonts/main/ofl/radiocanada/` and `.../ofl/atkinsonhyperlegiblemono/`.

| File | `res/font/` name | Axes | Bytes | Licence |
|---|---|---|---|---|
| `RadioCanada[wdth,wght].ttf` | `radio_canada_vf.ttf` | wght 300–700 (default 400), wdth 75–100 (default 100) | 455,656 | SIL OFL 1.1, `OFL-RadioCanada.txt` |
| `RadioCanada-Italic[wdth,wght].ttf` | `radio_canada_italic_vf.ttf` | same | 476,920 | SIL OFL 1.1, `OFL-RadioCanada.txt` |
| `AtkinsonHyperlegibleMono[wght].ttf` | `atkinson_mono_vf.ttf` | wght 200–800 (default 200) | 53,960 | SIL OFL 1.1, `OFL-AtkinsonHyperlegibleMono.txt` |

Total: 986,536 bytes (0.94 MB of the 1.5 MB budget). Radio Canada is version 2.104, Atkinson Mono 2.001.

Metrics (units per em 1000): Radio Canada ascent 945, descent 255, x-height 515, cap height 690, every digit 600 wide. Atkinson Mono ascent 984, descent 316, every glyph 632 wide.

### Loading in Compose

Width is not part of `FontFamily` matching, so build one family per role with a helper:

```kotlin
@OptIn(ExperimentalTextApi::class)
fun rc(weight: Int, width: Float, italic: Boolean = false) = FontFamily(
    Font(
        if (italic) R.font.radio_canada_italic_vf else R.font.radio_canada_vf,
        weight = FontWeight(weight),
        style = if (italic) FontStyle.Italic else FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight), FontVariation.width(width)),
    )
)

@OptIn(ExperimentalTextApi::class)
fun mono(weight: Int) = FontFamily(
    Font(R.font.atkinson_mono_vf, weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
)
```

Every `TextStyle` also sets:

- `fontFeatureSettings = "tnum"` on Time, TimeSmall, Data and Accent. Radio Canada's digits are lining and tabular by default (the font has `tnum` and `pnum`, no `lnum`), so this only guards against a future change.
- `platformStyle = PlatformTextStyle(includeFontPadding = false)` and `lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)`. Radio Canada's win metrics (1193 / 448) are much taller than its hhea metrics; without this the time sits lower than in the specimen.
- Never request `FontStyle.Italic` or a weight from the upright file without variation settings: synthetic bold and slant must not appear.

**Check on the device first.** If the port ignores `FontVariation`, Radio Canada falls back to 400 / width 100 (readable) but Atkinson Mono falls back to ExtraLight 200 (not readable). Test one screen with Time at 700 next to Terminal rows. If either is wrong, ship static instances instead: `fonttools varLib.instancer "RadioCanada[wdth,wght].ttf" wght=700 wdth=80 -o radio_canada_time.ttf`, one per row of the role table (sizes not measured; check the total against the 1.5 MB budget).

## Roles

| Role | sp | px | Family | Weight | Width | Letter-spacing | Line-height | Features |
|---|---|---|---|---|---|---|---|---|
| **Time** | 66 | 123.75 | Radio Canada | 700 (ambient 500) | 80 | −0.01 em | 59 sp (111 px, 0.90) | tnum |
| **TimeSmall** | 48 | 90 | Radio Canada | 700 | 85 | −0.005 em | 43 sp (81 px, 0.90) | tnum |
| **Title** | 18 | 33.75 | Radio Canada | 600 (700 for the focused app) | 84, fit 84 → 75 | 0 | 20 sp (37 px, 1.10); 18.5 sp when two lines | none |
| **Body** | 16 | 30 | Radio Canada | 500 | 90 | +0.005 em | 18 sp (34.5 px, 1.15) | none |
| **Data** | 16 | 30 | Radio Canada | 600 | 95 | 0 | 18 sp (1.15) | tnum |
| **Label** | 14 | 26.25 | Radio Canada | 600 (700 on Atlas tabs) | 92 (84 on tabs) | +0.015 em | 16 sp (30 px, 1.15) | none |
| **Accent** | 16 | 30 | Radio Canada Italic | 600 | 90 | +0.005 em | 18 sp (1.15) | tnum |
| **TimeMono** (Terminal) | 40 | 75 | Atkinson Mono | 700 | n/a | −0.02 em, colon tightened | 40 sp (1.00) | none |
| **MonoKey** (Terminal) | 18 | 33.75 | Atkinson Mono | 700 | n/a | 0 | 20 sp (1.10) | none |
| **Mono** (Terminal) | 15 | 28.125 | Atkinson Mono | 600 | n/a | 0 | row of 18 dp (34 px) | none |

Measured widths at these settings: Time "16:40" 282 px, TimeSmall 215 px, TimeMono 200 px, Title "Revisión de sprint" 259 px (243 px at width 75), ten Data digits 174 px, ten Mono characters 178 px, ten MonoKey characters 213 px.

**TimeMono colon.** A mono colon takes a full cell and reads "16 : 40". Build the time as an `AnnotatedString`: base `letterSpacing = (-0.02).em`; the digit before the colon gets `(-0.22).em`, the colon gets `(-0.24).em`. Target width for "16:40" is 200 px (106.5 dp).

### Colours used by type

| Use | Value |
|---|---|
| Primary ink (Time, Title, Data) | `#ffffff` |
| Secondary ink (Body words, date Label) | `#d6dae1` |
| Unfocused app label | `#e6e8ec` (first and last row `#cfd3da`) |
| Terminal keys | `#bcc2cb` |
| Accent (one amber element per screen, plus the date in Tarjetas) | `#ffb21e` |
| Ambient time | `#c9ccd2` |
| Ambient lines | `#b6bac1` |

No text uses opacity to dim; grey values are fixed so they do not sink further in sunlight.

## Hard floors

1. Nothing meant to be read is under 12 sp. The smallest role is Label at 14 sp, weight 600.
2. Body and Data are 14 sp or more. They are 16 sp here; Terminal rows are 15 sp.
3. The key datum of the screen (next event, or the focused app) is 18 sp or more: Title, or MonoKey in Terminal.
4. Figures never go below 14 sp. Radio Canada's 6, 8 and 9 start to converge at 13 sp.
5. No weight under 500 at any size. Weight 300 and 400 are not used, including in ambient.
6. Text keeps 12 px (6.4 dp) clear of the round edge; the bezel lip shadows the last millimetre.
7. Lowercase for labels. No uppercase tracking. Tracking never wider than +0.02 em.

## Usage rules

- **Time**: the hour in styles without cards (Constelación, Dial). **TimeSmall**: the hour when it shares a card or leaf (Tarjetas, Atlas).
- **Title**: one per screen. Fit rule: width 84; if wider than its budget, narrow to 75 (gains about 6 %, one character); if still wider, wrap to two lines where the style allows it, else ellipsis. Never shrink the size.
- **Data + Body**: a figure in Data followed by its words in Body, same size and baseline: "17:30 · en 50 min", "9° despejado", "4.812 pasos". The space belongs to the Body span. Always write "en 50 min", never "50 min" alone, so a countdown is not read as a duration.
- **Label**: date and battery. Date in secondary ink or amber; battery in white.
- **Accent**: one annotation line per screen ("1 h 08 de luz"), or the date in Atlas. At most 18 characters. Never for figures alone, never under 16 sp, never under weight 600.
- **Mono roles**: Terminal only. Atkinson Mono's zero is slashed and Radio Canada's is not; the two must never share a screen.
- **Zero and O**: Radio Canada's 0 and O differ only in width. Any code, ID or address is shown in the mono, which means only in Terminal.
- **Arrows and symbols**: none of the fonts has → ↓ ↑. Sunset, trend and direction marks are vector icons sized to the cap height (0.69 em).

## The five styles

| Style | Time | Key datum | Other text | Specimen |
|---|---|---|---|---|
| **Pila de tarjetas** | TimeSmall | Title | Label header (date amber, battery white), Data + Body | circle 1 |
| **Constelación** | Time | Title | Label date, Accent line, Data + Body | circles 2 and 8 |
| **Dial** | Time | Title | same as Constelación; hour marks, if kept, are Label 14 sp / 600 | circles 2 and 8 |
| **Terminal** | TimeMono | MonoKey with amber bar | Mono rows, keys `#bcc2cb`, values white | circle 4 |
| **Atlas con pestañas** | TimeSmall | Title (width 80) | date in Accent, Data footer, tab labels Label 14 sp / 700 / width 84 on the curve | circle 3 |

**Pila de tarjetas.** Top card: header at y 33 px (Label; date and battery, 18 px gap), TimeSmall, Title, Data + Body, ending at y 230 px. Then two chips of 46 px, one line each, both fully inside the circle. Cards are filled shapes (`#161b27`) without borders: a 1.5 px border is a hairline on this panel and clips against the round edge. Battery keeps its place in the header.

**Constelación and Dial.** Label date, Time, Accent line, short rule, Title, Data + Body. Leave 6 px for the ring. Dropped for good: the bottom strip of three figures and the uppercase tracked date.

**Terminal.** The mono passed the legibility judge for rows, with two fixes applied: the time is now 40 sp with a tightened colon (was 30 sp), and the next event is a MonoKey row at 18 sp / 700 with the time in amber and a 4 px amber bar, so "now" is marked by size, weight and colour. Four Mono rows follow, left-aligned at x 46 px with a 5-character key column. Keys are four letters or fewer (`aire`, `día`, `pila`, `paso`). Put the longest value in the first two rows. No prompt row.

**Atlas con pestañas.** The leaf is a disc of radius 144 px; the tab rail occupies radius 148–180 px on the right edge, four tabs of 34° each. Tab labels are lowercase Label on the arc, baseline radius 155 px; a tab centred below 120° (measured clockwise from 12 o'clock) reverses its path so the label is never upside down. "agenda" is the longest label that fits. Content is centred 12 px left of the screen centre.

**App list (all styles).** Five rows. The focused row is Title 18 sp / 700 in white, up to two lines of about 14 characters, with a 62 px disc. The other rows are Body size at weight 600 in `#e6e8ec`, one line, ellipsis after about 12 characters (9 in the first and last row). Size is never reduced toward the edges.

## Ambient

- Same role, same size, same position as the active screen. Only weight and colour change, so nothing moves on wake.
- Time and TimeSmall drop from 700 to 500 and to `#c9ccd2`. Solid fill. No outline digits: a 3 px outline is a hairline with a double contour and closes 6, 8 and 9.
- At most two more items: the date (Label, 600, `#b6bac1`) where the style already has it, and one line in Title (600, `#b6bac1`) with the next event as "17:30 sprint". If there is no event in the next hours, that line is empty; no filler.
- No amber, no cards, no ring, no Accent line, no Body-size grey text.
- Terminal ambient: TimeMono at weight 500 and the MonoKey row at 600, both grey; no other rows.
- Apply the system's burn-in offset to the whole block, not to single lines.

## Font scale

Sizes are in sp, with two limits, because PRODUCT.md asks to respect the system font scale and the layouts are tuned at 1.0:

- Time, TimeSmall and TimeMono do not scale. Convert from dp: `with(LocalDensity.current) { 66.dp.toSp() }`.
- Every other role scales up to a cap of 1.15: `fontScale.coerceAtMost(1.15f)`. At 1.15, Title is 20.7 sp, Body and Data 18.4 sp, Label 16.1 sp.
- Above 1.0 the character budgets below shrink by the same factor. Reflow order when a line no longer fits: drop the Accent line, then the third chip or the last Terminal row, then narrow Title to width 75.

## What fits on the 360 px circle

Usable width of a text line, with the 12 px edge clearance, by the vertical position of the line's centre:

| Line centre (px from top) | Usable width | Title 18 sp | Body / Data / Accent 16 sp | Label 14 sp | Mono 15 sp | MonoKey 18 sp |
|---|---|---|---|---|---|---|
| 50 | 189 px | 13 | 13 | 16 | 10 | 8 |
| 90 | 268 px | 18 | 18 | 23 | 15 | 12 |
| 130–230 | 312 px | 21 | 21 | 27 | 17 | 14 |
| 270 | 268 px | 18 | 18 | 23 | 15 | 12 |
| 300 | 214 px | 14 | 14 | 18 | 12 | 10 |
| 325 | 141 px | 9 | 9 | 12 | 7 | 6 |

Counts are characters of ordinary Spanish text including spaces (about 14.4 px per character for Title and Body, 11.5 px for Label, 17.8 px for Mono, 21.3 px for MonoKey). Subtract 6 px per side for a ring and 40 px for the Atlas rail.

Lines per screen:

| Style | What fits |
|---|---|
| Constelación / Dial | Time plus 4 lines: Label, Accent, Title, Data + Body. Nothing else. |
| Pila de tarjetas | TimeSmall plus 5 lines: header, Title, Data + Body, and two one-line chips. |
| Atlas | TimeSmall plus 4 lines (date, Title, Data + Body, footer of three figures) and 4 tabs. |
| Terminal | TimeMono, 1 MonoKey row (14 characters: time plus an 8-character name) and 4 Mono rows of 17 characters. |
| App list | 5 rows: 4 of one line and the focused one of two lines. |
| Ambient | Time plus 2 lines. |

Circle 8 of the specimen shows the budget at its limit: a 20-character Title at width 75, an 18-character Accent line and a 17-character Data + Body line.

## How the judges' problems were closed

| Problem | Resolution |
|---|---|
| Time too small (A 60 sp, B 52 sp) | Time 66 sp / 700 / width 80; TimeSmall 48 sp |
| Ambient at weight 300 and dim grey | Weight 500, `#c9ccd2`; ambient line is Title size, 600, `#b6bac1`, with the next event |
| Terminal time 30 sp with split colon | TimeMono 40 sp, colon tightened to 200 px total |
| Terminal rows 14 sp, weak keys, values at the edge, event not marked | Rows 15 sp, keys `#bcc2cb`, 17-character budget, event in MonoKey 18 sp / 700 with amber bar |
| Label 13 sp, grey battery | Label 14 sp; battery white |
| Third chip cut, card border clipped | Two chips fully inside; cards are fills without borders |
| Title touching the time | More space between TimeSmall and Title (Title at y 147 px) |
| Accent line long and tight under the time | 16 sp italic 600, moved clear of the digits, capped at 18 characters |
| Body grey words vanish in sun | Secondary ink raised to `#d6dae1`, Body 16 sp |
| App rows dimmed and shrunk; focus only by disc | All rows 16 sp / 600 near-white; focused row 18 sp / 700 white |
| 6 / 9 converge when small | Figures never under 14 sp |
| Two zero shapes | Mono confined to Terminal by rule |
| "50 min" without "en" | "en" is mandatory |
| No slack for font scale | Cap at 1.15, fixed time sizes, reflow order |
| Tall metrics push the time low | `includeFontPadding = false`, explicit line heights |
| Variable-axis risk on the port | Device check first, static-instance fallback command given |
| No Atlas specimen | Circle 3 |
| No arrows | Vector icons |

## Known limits

- Radio Canada has no slashed zero and its maximum weight is 700; there is no heavier weight to add for sunlight.
- The width axis stops at 75 and narrows Title by only 6 %. Long calendar titles will end in an ellipsis.
- Terminal's key row holds 14 characters, so an event name is cut to 8.
- The font-scale rules are specified but were not rendered at 1.15.
- Rendered in headless Chrome with greyscale antialiasing, not on the watch's PenTile panel. Ambient grey at weight 500 and the Accent italic are the first things to check on glass.
- `impeccable taste` returned "Run impeccable login to sign in with taste access", so only `impeccable context` (PRODUCT.md and the Atlas surface brief) informed this.
- The verdict text received for this decision was cut off after the second judge; the third judge's verdict was not available.

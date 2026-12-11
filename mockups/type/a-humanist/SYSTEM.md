# Type system A: humanist sans

One humanist sans does everything through weight and width. A monospaced companion carries the Terminal style. Nothing meant to be read is smaller than 13 sp.

Target: round AMOLED, 360 × 360 px, density 1.875, so **px = sp × 1.875** and 1 px = 0.085 mm.

See `specimen.png` (exact watch pixels) and `specimen-wrist.png` (half scale, roughly the size on the wrist). Rebuild both with `./render.sh`.

## Families and files

| File (in `fonts/`) | Family | Axes | Size | Licence |
|---|---|---|---|---|
| `RadioCanada[wdth,wght].ttf` | Radio Canada 2.104 | wght 300–700, wdth 75–100 | 455,656 B | SIL OFL 1.1, `OFL-RadioCanada.txt` |
| `AtkinsonHyperlegibleMono[wght].ttf` | Atkinson Hyperlegible Mono 2.001 | wght 200–800 | 53,960 B | SIL OFL 1.1, `OFL-AtkinsonHyperlegibleMono.txt` |

Total: 509,616 B (about 0.5 MB of the 1.5 MB budget).

Source: `raw.githubusercontent.com/google/fonts/main/ofl/radiocanada/` and `.../ofl/atkinsonhyperlegiblemono/`. Both files were checked with `file`, `fc-scan` (both report a variable instance) and fontTools (axes, GSUB, cmap).

For `res/font/` the files must be renamed to lowercase with underscores, for example `radio_canada_vf.ttf` and `atkinson_hyperlegible_mono_vf.ttf`.

### Why these two

**Radio Canada** was drawn for a broadcaster's screens and captions. What matters here:

- Sturdy strokes even at its lightest weight (300); there is no hairline anywhere in the file.
- Large x-height (515/1000 against a 690 cap height) and open apertures in a, c, e, s.
- `I` has serifs, `l` has a tail, `1` has a flag: "1l I" is three distinct shapes.
- Digits are tabular by default (all ten are 600 units wide), so the time does not jitter.
- A real width axis (75–100), which is the tool for fitting Spanish labels on a round screen.
- Full Spanish coverage: áéíóúñü ÁÉÍÓÚÑÜ ¿ ¡ · ° % € all present.

**Atkinson Hyperlegible Mono** was drawn for low-vision readers. It has a slashed zero by default, a very distinct 1/l/I, and it costs 54 KB. It is used only where columns must align.

No italic file is included. A sans italic at 15 sp on a watch reads worse than the upright, and Radio Canada Italic would add 477 KB. The "italic line" of Constelación becomes an accent-colour line.

## Scale

| Role | sp | px | Family | Weight | Width | Letter-spacing | Line-height |
|---|---|---|---|---|---|---|---|
| **Time** | 60 | 112.5 | Radio Canada | 600 (ambient: 300) | 88 | −0.01 em | 0.90 |
| **TimeSmall** | 44 | 82.5 | Radio Canada | 600 | 92 | −0.005 em | 0.90 |
| **TimeMono** (Terminal only) | 30 | 56.25 | Atkinson Mono | 700 | n/a | −0.01 em | 1.00 |
| **Title** | 18 | 33.75 | Radio Canada | 600 | 84, may flex 75–100 | 0 | 1.10 (1.02 when two lines) |
| **Body** | 15 | 28.1 | Radio Canada | 500 | 90 | +0.005 em | 1.15 |
| **Data** | 15 | 28.1 | Radio Canada | 600 | 95 | 0, tabular | 1.15 |
| **DataMono** (Terminal only) | 14 | 26.25 | Atkinson Mono | 600 (700 for emphasis) | n/a | 0 | rows of 36 px (19 dp) |
| **Label** | 13 | 24.4 | Radio Canada | 600 | 92 | +0.015 em | 1.15 |

Floors, met by every role: nothing below 12 sp (smallest is Label at 13 sp, weight 600); body and data at 14 sp or more; the thing that matters now (Title, the next event) at 18 sp.

Colours used in the specimen: ink `#ffffff`, secondary `#c4c8d0`, Terminal keys `#a4a9b3`, accent `#ffb21e`, ambient time `#9a9da3`, ambient line `#8c8f96`.

## Usage rules

**Time.** The hour, centred, in styles without cards (Constelación, Dial, Atlas). Width 88 keeps "16:40" at 265 px, which leaves room for a ring or tab rail. In ambient the size and position stay the same and only the weight drops to 300 and the colour to grey, so nothing jumps when the screen wakes.

**TimeSmall.** The hour when it shares a card with other content (Pila de tarjetas).

**Title.** The one thing that matters now: the next event, or the focused app. One per screen. Fit by narrowing width from 100 down to 75 before truncating. In the app list the focused row may wrap to two lines.

**Body.** Words that accompany a figure ("despejado", "pasos", "· en 50 min") and unfocused list rows. Use secondary ink so the figure next to it leads.

**Data.** Figures: times, temperature, percentage, steps. Always white, always weight 600. Pair with Body for the unit, same size and baseline.

**Label.** Date and battery in a header row. Lowercase only ("vie 11 dic"). Never uppercase, never tracked wider than +0.015 em, never below weight 600, never more than about 12 characters.

**DataMono and TimeMono.** Terminal style only. Keys in grey, values in white, the next event's time in accent. Do not mix mono figures into the other four styles: its zero is slashed and Radio Canada's is not.

**Weights.** Three in active use: 500 (words), 600 (figures, titles, labels), 300 (ambient time only). Do not use 300 or 400 for anything below Time size.

**Compose.** `Font(R.font.radio_canada_vf, variationSettings = FontVariation.Settings(FontVariation.weight(600), FontVariation.width(88f)))`. Tabular figures are the font's default, so no feature setting is needed. Letter-spacing values above are in em.

## What was dropped from each layout

**Pila de tarjetas.** Sunset time ("↓ 17:48"), the dot before the date, and the outlined sun icon (now a solid disc). Text is centred instead of left-aligned, because centred lines use the chord of the circle better. The first card now runs under the top edge instead of floating inside the circle. Kept: date, battery, time, event, countdown, weather, steps. The page-indicator dashes on the right edge were not drawn and would have to live in the 13 px margin.

**Constelación / Dial.** The bottom strip "9°  62 %  4.812", the "12" and "00" hour marks, the uppercase tracked date (now lowercase Label), and the italic (now an accent-colour line). Kept: date, time, daylight line, event, countdown.

**Terminal.** The rows "red wifi · 192.168.1.42" and "claude launcher · 22 min", "ocaso 17:48", and the place ("Meet"). The date moved into a row. Five rows fit, each with a key of up to 5 characters and a value of up to 12 in the three middle rows and about 10 in the first and last. An IP address does not fit at this size.

**Apps.** Five rows are visible instead of six or seven; the first and last are dimmed peeks. Only the focused row can show a long name in full (two lines). Unfocused long names will truncate.

**Ambient.** Everything except the time and one line.

## Honest weaknesses

- **Zero and O.** Radio Canada has no slashed zero. "0" is narrower than "O" but the difference is modest (see circle 6). In practice figures and words rarely mix in these layouts, but an alphanumeric code would be ambiguous. The mono solves it only inside Terminal.
- **Two zeros.** The slashed mono zero and the plain sans zero are visibly different designs. Switching between Terminal and another style shows it.
- **Terminal breaks the 18 sp rule for the next event.** All rows are 14 sp; the event is marked by accent colour only. The time is 30 sp, half of what the other styles give it.
- **Maximum weight is 700.** There is no heavy or black weight for sunlight. 600 is close to the ceiling, so there is little left to add if it looks thin outdoors.
- **Minimum width is 75.** "Configuración del sistema" still needs two lines at 18 sp. A family with a narrower extreme would fit it in one.
- **No arrows.** Neither font has → or ↓. Sunset and trend marks need a vector icon or a word.
- **No italic.** The current designs use italics as a voice; this system replaces that with colour, which is a flatter hierarchy.
- **Tight margins.** The closest text sits 9–13 px (about 1 mm) from the round edge: the header row in Tarjetas and the first and last Terminal rows. The physical bezel lip may shadow that.
- **Not tested on glass.** Headless Chrome renders with greyscale antialiasing on a sharp monitor. The watch's PenTile AMOLED will soften the 1.5 px card borders and thin grey strokes. Ambient weight 300 in dim grey is the most at risk.
- **Font scale.** Nothing here was tried at the system's 130 % font scale. Time at 60 sp cannot grow; the layouts would need a cap on scaling for Time and TimeSmall.
- **`impeccable taste` was not consulted.** It requires a signed-in account, so only `impeccable context` informed this work.

"""Cuts a static Roboto down to the clock's glyphs and moves every outline point along its
normal by `delta` font units (negative = thinner). A small, uniform change of stem weight.
Usage: reweight.py in.ttf delta out.ttf"""
import sys, math
from fontTools.ttLib import TTFont
from fontTools.subset import Subsetter, Options

src, delta, out = sys.argv[1], float(sys.argv[2]), sys.argv[3]
f = TTFont(src)
o = Options(); o.layout_features = []; o.hinting = False; o.name_IDs = [0, 1, 2, 3, 4, 6, 13]
s = Subsetter(o); s.populate(text="0123456789: "); s.subset(f)

def offset_contour(pts, d):
    n = len(pts)
    def direction(i, step):
        j = i
        for _ in range(n):
            j = (j + step) % n
            dx, dy = pts[j][0] - pts[i][0], pts[j][1] - pts[i][1]
            l = math.hypot(dx, dy)
            if l > 1e-6:
                return (dx / l * step, dy / l * step)
        return (0.0, 0.0)
    res = []
    for i in range(n):
        din, dout = direction(i, -1), direction(i, 1)   # both point "forward" along the contour
        nin, nout = (-din[1], din[0]), (-dout[1], dout[0])  # left normals: outward for clockwise outers
        dot = nin[0] * nout[0] + nin[1] * nout[1]
        k = d / max(1.0 + dot, 0.35)                     # mitre, limited at sharp corners
        res.append((round(pts[i][0] + (nin[0] + nout[0]) * k), round(pts[i][1] + (nin[1] + nout[1]) * k)))
    return res

if delta:
    for name in f.getGlyphOrder():
        g = f['glyf'][name]
        if g.numberOfContours <= 0:
            continue
        start = 0
        coords = list(g.coordinates)
        for end in g.endPtsOfContours:
            coords[start:end + 1] = offset_contour(coords[start:end + 1], delta)
            start = end + 1
        for i, c in enumerate(coords):
            g.coordinates[i] = c
        g.recalcBounds(f['glyf'])
for tag in ('GPOS', 'GSUB', 'GDEF'):
    if tag in f: del f[tag]
f.save(out)
print(out, f.getGlyphOrder())

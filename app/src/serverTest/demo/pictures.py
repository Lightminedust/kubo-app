# The pictures of the shop of the filmed demonstrations, drawn here so that they belong to nobody: pictures.py folder
import math, random, struct, sys, zlib
class Picture:
    """A still life painted row by row: a wall, a floor, and shapes lit from the left."""
    def __init__(self, w, h, wall, floor, line):
        self.w, self.h = w, h
        self.rows = [[tuple(c * (1.04 - 0.16 * x / w - 0.10 * abs(y / h - line)) for c in (wall if y < line * h else floor))
                      for x in range(w)] for y in range(h)]
    def span(self, y, a, b, colour, light=0.3, alpha=1.0):
        if not 0 <= y < self.h or b <= a: return
        row = self.rows[y]
        for x in range(max(0, int(a)), min(self.w, int(b) + 1)):
            part = alpha * min(1, x + 1 - a, b - x)
            if part > 0:
                lit = 1 + light * (0.4 - (x - a) / (b - a))
                row[x] = tuple(o * (1 - part) + min(255, c * lit) * part for o, c in zip(row[x], colour))
    def poly(self, points, colour, light=0.3, alpha=1.0):
        for y in range(int(min(p[1] for p in points)), int(max(p[1] for p in points)) + 1):
            at = sorted(x1 + (y + 0.5 - y1) * (x2 - x1) / (y2 - y1) for (x1, y1), (x2, y2) in zip(points, points[1:] + points[:1])
                        if (y1 <= y + 0.5) != (y2 <= y + 0.5))
            for a, b in zip(at[::2], at[1::2]): self.span(y, a, b, colour, light, alpha)
    def oval(self, cx, cy, rx, ry, colour, light=0.3, alpha=1.0):
        for y in range(int(cy - ry), int(cy + ry) + 1):
            k = 1 - ((y + 0.5 - cy) / ry) ** 2
            if k > 0: self.span(y, cx - rx * math.sqrt(k), cx + rx * math.sqrt(k), colour, light, alpha)
    def shadow(self, cx, cy, rx, ry):
        for i in range(8): self.oval(cx, cy, rx * (1.15 - i * 0.07), ry * (1.15 - i * 0.07), (40, 30, 28), 0, 0.07)
    def turned(self, cx, top, bottom, half, colour, light=0.6, alpha=1.0):
        for y in range(int(top), int(bottom)):
            r = half((y - top) / (bottom - top)); self.span(y, cx - r, cx + r, colour, light, alpha)
    def save(self, path):
        grain = random.Random(path)
        rows = b"".join(b"\0" + bytes(max(0, min(255, int(c + n))) for px in row for n in (grain.gauss(0, 2.2),) for c in px) for row in self.rows)
        chunk = lambda kind, data: struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
        with open(path, "wb") as out:
            out.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", self.w, self.h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows, 6)) + chunk(b"IEND", b""))
OAK, DARK, LINEN, CLAY, INK = (186, 134, 82), (132, 90, 52), (240, 226, 200), (64, 104, 140), (52, 56, 64)
def table(p, x, y, s):
    p.shadow(x, y + 172 * s, 230 * s, 16 * s)
    for side in (-1, 1):
        p.poly([(x + side * 150 * s, y), (x + side * 176 * s, y), (x + side * 170 * s, y + 158 * s), (x + side * 160 * s, y + 158 * s)], DARK)
        p.poly([(x + side * 206 * s, y), (x + side * 178 * s, y), (x + side * 200 * s, y + 172 * s), (x + side * 212 * s, y + 172 * s)], OAK)
    p.poly([(x - 206 * s, y), (x + 206 * s, y), (x + 200 * s, y + 26 * s), (x - 200 * s, y + 26 * s)], DARK, 0.2)
    p.poly([(x - 196 * s, y - 26 * s), (x + 196 * s, y - 26 * s), (x + 236 * s, y), (x - 236 * s, y)], (206, 156, 102), 0.25)
    for k in range(5): p.poly([(x - (200 + 6 * k) * s, y - (22 - 4.6 * k) * s), (x + (150 + 12 * k) * s, y - (22 - 4.6 * k) * s), (x + (150 + 12 * k) * s, y - (20.6 - 4.6 * k) * s)], DARK, 0, 0.5)
    p.poly([(x - 236 * s, y), (x + 236 * s, y), (x + 236 * s, y + 10 * s), (x - 236 * s, y + 10 * s)], OAK, 0.2)
def lamp(p, x, y, s):
    for i in range(10): p.oval(x, y - 200 * s, (250 - i * 16) * s, (200 - i * 13) * s, (255, 226, 160), 0, 0.035)
    p.shadow(x, y + 2 * s, 74 * s, 9 * s)
    p.oval(x, y - 6 * s, 62 * s, 12 * s, INK, 0.6)
    p.turned(x, y - 180 * s, y - 8 * s, lambda k: 4.5 * s, (178, 142, 84), 0.9)
    p.turned(x, y - 300 * s, y - 160 * s, lambda k: (62 + 46 * k) * s, LINEN, 0.35)
    for k in range(-5, 6): p.poly([(x + k * 11.5 * s, y - 300 * s), (x + k * 11.5 * s + 1.2, y - 300 * s), (x + k * 20 * s + 1.2, y - 160 * s), (x + k * 20 * s, y - 160 * s)], (214, 192, 156), 0, 0.5)
    p.oval(x, y - 160 * s, 108 * s, 8 * s, (255, 240, 204), 0.1)
def vase(p, x, y, s):
    for lean, tall in ((-70, 250), (16, 290), (84, 230)):
        p.poly([(x - 3 * s, y - 190 * s), (x + 3 * s, y - 190 * s), (x + (lean + 1) * s, y - (190 + tall) * s), (x + (lean - 1) * s, y - (190 + tall) * s)], (92, 82, 58))
        for k in range(3, 10):
            at, side = k / 10, 1 if k % 2 else -1
            p.oval(x + (lean * at + side * 15) * s, y - (190 + tall * at) * s, 15 * s, 7 * s, (118, 140, 96) if k % 3 else (142, 160, 112), 0.5)
    p.shadow(x, y, 96 * s, 11 * s)
    shape = lambda k: (30 + 58 * math.sin(math.pi * min(1, max(0, k - 0.12) / 0.88) ** 0.8) ** 0.9 + (10 * k if k > 0.12 else 6 * (0.12 - k) / 0.12)) * s
    p.turned(x, y - 200 * s, y, shape, CLAY, 0.8)
    for at in (0.42, 0.5):
        for y0 in range(int(y - 200 * s + 200 * s * at), int(y - 200 * s + 200 * s * at + 5 * s)):
            r = shape((y0 - (y - 200 * s)) / (200 * s)); p.span(y0, x - r, x + r, (226, 220, 204), 0.7)
    p.oval(x, y - 200 * s, 36 * s, 6 * s, (30, 52, 74), 0.2)
def chair(p, x, y, s):
    p.shadow(x, y + 6 * s, 130 * s, 14 * s)
    for dx, dy in ((-104, -4), (104, -4), (-52, 10), (52, 10), (0, 14)):
        p.poly([(x - 7 * s, y - 40 * s), (x + 7 * s, y - 40 * s), (x + (dx + 6) * s, y + (dy - 10) * s), (x + (dx - 6) * s, y + (dy - 10) * s)], INK)
        p.oval(x + dx * s, y + (dy - 3) * s, 9 * s, 9 * s, (34, 36, 42), 0.8)
    p.turned(x, y - 136 * s, y - 32 * s, lambda k: (7 if k < 0.55 else 11) * s, (150, 154, 160), 1.0)
    p.poly([(x + 60 * s, y - 330 * s), (x + 74 * s, y - 330 * s), (x + 60 * s, y - 140 * s), (x + 44 * s, y - 140 * s)], INK)
    p.poly([(x - 78 * s, y - 366 * s), (x + 78 * s, y - 366 * s), (x + 92 * s, y - 350 * s), (x + 80 * s, y - 216 * s), (x + 66 * s, y - 204 * s), (x - 66 * s, y - 204 * s), (x - 80 * s, y - 216 * s), (x - 92 * s, y - 350 * s)], (196, 104, 74), 0.35)
    p.oval(x, y - 152 * s, 108 * s, 24 * s, (164, 82, 58), 0.35)
    p.oval(x, y - 160 * s, 108 * s, 23 * s, (210, 118, 86), 0.35)
def rug(p, x, y, s):
    red, cream, blue, sand = (158, 62, 52), (236, 222, 196), (52, 74, 104), (206, 152, 92)
    box = lambda a, b, c, d, colour, alpha=1.0: p.poly([(x + a * s, y + b * s), (x + c * s, y + b * s), (x + c * s, y + d * s), (x + a * s, y + d * s)], colour, 0.12, alpha)
    for i in range(6): box(-268 + i, -160 + i, 280 - i, 176 - i, (40, 30, 28), 0.06)
    for k in range(52):
        for side in (-1, 1): p.poly([(x + side * 262 * s, y + (-154 + k * 6) * s), (x + side * 286 * s, y + (-152 + k * 6 + k % 3) * s), (x + side * 262 * s, y + (-151 + k * 6) * s)], cream, 0)
    box(-264, -156, 264, 156, red); box(-248, -140, 248, 140, cream); box(-240, -132, 240, 132, blue); box(-214, -108, 214, 108, red)
    for k in range(-9, 10): p.poly([(x + (k * 24 - 8) * s, y - 120 * s), (x + k * 24 * s, y - 128 * s), (x + (k * 24 + 8) * s, y - 120 * s), (x + k * 24 * s, y - 112 * s)], sand, 0); p.poly([(x + (k * 24 - 8) * s, y + 120 * s), (x + k * 24 * s, y + 112 * s), (x + (k * 24 + 8) * s, y + 120 * s), (x + k * 24 * s, y + 128 * s)], sand, 0)
    for k in (-1, 0, 1):
        for r, colour in ((84, cream), (72, blue), (52, sand), (34, red), (16, cream)):
            p.poly([(x + (k * 140 - r * 0.8) * s, y), (x + k * 140 * s, y - r * s), (x + (k * 140 + r * 0.8) * s, y), (x + k * 140 * s, y + r * s)], colour, 0.12)
folder = sys.argv[1]
for name, w, h, wall, floor, line, draw in (
        ("oak-table", 720, 540, (222, 214, 202), (188, 172, 152), 0.72, lambda p: (table(p, 360, 300, 1.15), vase(p, 300, 288, 0.42))),
        ("linen-lamp", 720, 540, (96, 104, 104), (126, 96, 70), 0.78, lambda p: lamp(p, 360, 460, 1.3)),
        ("wool-rug", 720, 540, (206, 190, 168), (206, 190, 168), 1.0, lambda p: rug(p, 360, 270, 1.08)),
        ("desk-chair", 720, 540, (208, 216, 214), (176, 168, 158), 0.76, lambda p: chair(p, 360, 470, 1.15)),
        ("ceramic-vase", 720, 540, (232, 220, 204), (204, 184, 160), 0.76, lambda p: vase(p, 360, 480, 0.95)),
        ("banner", 960, 420, (214, 206, 194), (178, 158, 136), 0.80, lambda p: (table(p, 560, 208, 0.95), lamp(p, 700, 196, 0.6), vase(p, 450, 196, 0.36), chair(p, 190, 372, 0.82)))):
    picture = Picture(w, h, wall, floor, line); draw(picture); picture.save(f"{folder}/{name}.png")

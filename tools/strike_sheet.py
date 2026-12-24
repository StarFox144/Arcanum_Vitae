"""Раскадровка ударов оружием без игры (п. 4.129): читает кадры из client/Strike.java и рисует оружие в руке от первого
лица и бойца от третьего — теми же преобразованиями, что и Minecraft с GeckoLib.

Из корня мода:  python tools/strike_sheet.py out.png [УДАР[:предмет] …]     (без имён — вся серия каждого оружия)
"""
import json
import pathlib
import re
import sys

import numpy as np
from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parent.parent
RES = ROOT / "src/main/resources/assets/arcanum"
SRC = (ROOT / "src/main/java/arcanum/client/Strike.java").read_text(encoding="utf-8")
PHASES = (0.0, 0.12, 0.24, 0.36, 0.48, 0.6, 0.72, 0.86)
W, H = 200, 118


def R(axis, deg):
    a = np.radians(deg)
    c, s = np.cos(a), np.sin(a)
    m = np.eye(4)
    i, j = {"x": (1, 2), "y": (2, 0), "z": (0, 1)}[axis]
    m[i, i] = m[j, j] = c
    m[i, j], m[j, i] = -s, s
    return m


def T(x, y, z):
    m = np.eye(4)
    m[:3, 3] = x, y, z
    return m


def rows(text, width):
    out = [[0.0] * width] + [[float(v) for v in r.split()] for r in text.split("|")]
    if out[-1][0] < 1:
        out.append([1.0] + [0.0] * (width - 1))
    return np.array(out)


def strikes():
    out = {}
    for m in re.finditer(r'^    ([A-Z_]+)\((\d+), Sound\.\w+, .*?((?:"[^"]*"[,\s)]*){2,3})[,;]', SRC, re.S | re.M):
        a, b, *c = re.findall(r'"([^"]*)"', m.group(3))
        if a:
            out[m.group(1)] = (int(m.group(2)), rows(a, 7), rows(b, 6), rows(c[0], 5) if c else rows("1 0 0 0 0", 5))
    return out


def sets():
    return {n: [x.strip() for x in s.split(",")][2:] for n, s in re.findall(r'entry\("(\w+)", new Set\(([^)]*)\)\)', SRC)}


def spline(p, k):
    n, i = len(k), 1
    while i < n - 1 and p > k[i][0]:
        i += 1
    dp = max(1e-4, k[i][0] - k[i - 1][0])
    t = min(1, max(0, (p - k[i - 1][0]) / dp))
    m0 = (k[i][1:] - k[i - 2][1:]) / (k[i][0] - k[i - 2][0]) if i >= 2 else 0 * k[0][1:]
    m1 = (k[i + 1][1:] - k[i - 1][1:]) / (k[i + 1][0] - k[i - 1][0]) if i + 1 < n else 0 * k[0][1:]
    return ((2 * t ** 3 - 3 * t ** 2 + 1) * k[i - 1][1:] + (t ** 3 - 2 * t * t + t) * dp * m0
            + (3 * t * t - 2 * t ** 3) * k[i][1:] + (t ** 3 - t * t) * dp * m1)


def weapon(name):
    """Пиксели оружия: точки в осях предмета (до трансформа вида) и цвета."""
    geo = json.loads((RES / f"geo/item/{name}.geo.json").read_text(encoding="utf-8"))["minecraft:geometry"][0]
    tex = np.array(Image.open(RES / f"textures/geo/{name}.png").convert("RGBA"))
    pts, col = [], []
    px = min(c["size"][0] for b in geo["bones"] if b["name"].endswith("_px") for c in b.get("cubes", ()))  # пиксель спрайта
    for b in geo["bones"]:
        if not b["name"].endswith("_px") or b["name"] in ("pull_1_px", "pull_2_px", "pull_3_px"):
            continue
        for c in b.get("cubes", ()):  # кубы слиты по нескольку пикселей (п. 4.130) — раскладываем обратно
            o, s = np.array(c["origin"]), np.array(c["size"])
            f = c["uv"].get("north") or c["uv"].get("south")
            if not f:
                continue
            (u, v), (du, dv) = f["uv"], f["uv_size"]
            if "north" not in c["uv"]:
                u, du = u + du, -du
            nx, ny = max(1, round(s[0] / px)), max(1, round(s[1] / px))
            for gx in range(nx):
                for gy in range(ny):
                    q = o + np.array([(gx + 0.5) * s[0] / nx, (gy + 0.5) * s[1] / ny, s[2] / 2])
                    pts.append((R("z", b.get("rotation", (0, 0, 0))[2]) @ np.array([-q[0], q[1], q[2], 1]))[:3] / 16)
                    tx = u + (gx + 0.5) * du / nx
                    col.append(tex[int(v + (ny - 1 - gy + 0.5) * dv / ny), int(tx)][:3])
    d = json.loads((RES / f"models/item/{name}.json").read_text(encoding="utf-8"))["base"]["display"]
    size = px / 16
    return np.array(pts), np.array(col), d, size


def display(d, ctx):
    t = d[ctx]
    rx, ry, rz = t["rotation"]
    return T(*(v / 16 for v in t["translation"])) @ R("x", rx) @ R("y", ry) @ R("z", rz) @ np.diag([*t["scale"], 1.0]) @ T(0, 0.01, 0)


def splat(img, cam, col, f, cx, cy, px):
    zs = -cam[:, 2]
    for i in np.argsort(-zs):
        if zs[i] < 0.05:
            continue
        x, y, r = cx + cam[i, 0] / zs[i] * f, cy - cam[i, 1] / zs[i] * f, max(0.8, px / zs[i] * f / 2)
        img.rectangle((x - r, y - r, x + r, y + r), fill=tuple(int(v) for v in col[i]))


def first(draw, ox, w, k, p):
    pts, col, d, size = w
    x, y, z, yaw, roll, pitch = spline(p, k)
    m = (T(0.56, -0.52, -0.72) @ T(x, y, z) @ R("y", yaw) @ R("z", roll) @ R("y", 45) @ R("x", pitch) @ R("y", -45)
         @ display(d, "firstperson_righthand"))
    cam = (np.c_[pts, np.ones(len(pts))] @ m.T)[:, :3]
    img = Image.new("RGB", (W, H), (118, 140, 160))
    g = ImageDraw.Draw(img)
    g.rectangle((0, H * 0.55, W, H), fill=(104, 112, 104))
    splat(g, cam, col, H / 2 / np.tan(np.radians(35)), W / 2, H / 2, size * d["firstperson_righthand"]["scale"][0])
    g.line((W / 2 - 3, H / 2, W / 2 + 3, H / 2), fill=(255, 255, 255))
    draw.paste(img, ox)


def box(m, x, y, z, w, h, d, c):
    """Коробка модели игрока — точками: достаточно, чтобы видеть позу."""
    g = [np.linspace(a + 0.5, a + n - 0.5, n) for a, n in ((x, w), (y, h), (z, d))]
    p = np.stack(np.meshgrid(*g), -1).reshape(-1, 3)
    shell = ((p[:, 0] < x + 1) | (p[:, 0] > x + w - 1) | (p[:, 1] < y + 1) | (p[:, 1] > y + h - 1) | (p[:, 2] < z + 1) | (p[:, 2] > z + d - 1))
    p = p[shell]
    shade = np.where(p[:, 2] < z + 1, 1.0, 0.78)
    return (np.c_[p / 16, np.ones(len(p))] @ m.T)[:, :3], np.clip(np.outer(shade, c), 0, 255)


def third(draw, ox, w, k, body, p, yaw):
    pts, col, d, size = w
    ax, ay, az, tilt, other = spline(p, k)
    ax, ay = ax - 0.36, ay - 0.15
    deg = np.degrees
    arm = T(-5 / 16, 2 / 16, 0) @ R("z", deg(az)) @ R("y", deg(ay)) @ R("x", deg(ax))
    ox2, oy2 = other_arm(ax, ay)
    lx, ly = ox2 * other, oy2 * other
    left = T(5 / 16, 2 / 16, 0) @ R("y", deg(ly)) @ R("x", deg(lx))
    hand = arm @ R("x", -90) @ R("y", 180) @ T(1 / 16, 0.125, -0.625) @ R("x", deg(tilt)) @ display(d, "thirdperson_righthand")
    turn, lean, step, leg = spline(p, body)  # тело: поворот, наклон, шаг, нога впереди (HandAnimations.turn)
    legs = [T(x / 16, 12 / 16, 0) @ R("x", deg(a)) @ T(0, -12 / 16, 0) for x, a in ((0, leg * 0.8), (0, -leg))]
    parts = [box(np.eye(4), -4, -8, -4, 8, 8, 8, (222, 178, 142)), box(np.eye(4), -4, 0, -2, 8, 12, 4, (70, 120, 170)),
             box(legs[0], -4, 12, -2, 4, 12, 4, (60, 62, 110)), box(legs[1], 0, 12, -2, 4, 12, 4, (70, 72, 124)),
             box(arm, -3, -2, -2, 4, 12, 4, (90, 150, 200)), box(left, -1, -2, -2, 4, 12, 4, (84, 138, 186)),
             ((np.c_[pts, np.ones(len(pts))] @ hand.T)[:, :3], col)]
    q = np.concatenate([a for a, _ in parts])
    c = np.concatenate([b for _, b in parts])
    q = np.c_[-q[:, 0], -q[:, 1], q[:, 2]] + (0, 0.55, 0)      # модель игрока перевёрнута: y вниз, перёд — к −z
    pose = T(0, -0.95, -step) @ R("x", -lean) @ R("y", turn) @ T(0, 0.95, 0)
    q = (np.c_[q, np.ones(len(q))] @ (T(0, 0, -4.0) @ R("x", 8) @ R("y", 180 + yaw) @ pose).T)[:, :3]
    img = Image.new("RGB", (W, H + 40), (150, 160, 172))
    splat(ImageDraw.Draw(img), q, c, 150, W / 2, H / 2 + 24, 0.066)
    draw.paste(img, ox)


def other_arm(ax, ay):
    """Вторая рука тянется к кулаку: HandAnimations.otherHand."""
    return ax * 0.92 - 0.12, 0.62 + 0.55 * ay


def main():
    out, names = sys.argv[1], sys.argv[2:]
    table = strikes()
    jobs = []
    if names:
        for n in names:
            s, _, item = n.partition(":")
            jobs.append((s, item or next((i for i, c in sets().items() if s in c), "ether_steel_sword")))
    else:
        seen = set()
        for item, combo in sets().items():
            for s in combo:
                if s in table and s not in seen:
                    seen.add(s)
                    jobs.append((s, item))
    sheet = Image.new("RGB", (W * len(PHASES), (2 * H + 40) * len(jobs)))
    cache = {}
    for j, (s, item) in enumerate(jobs):
        w = cache.setdefault(item, weapon(item))
        ticks, a, b, body = table[s]
        y = j * (2 * H + 40)
        for i, p in enumerate(PHASES):
            first(sheet, (i * W, y), w, a, p)
            third(sheet, (i * W, y + H), w, b, body, p, -38)
        ImageDraw.Draw(sheet).text((4, y + 3), f"{s} · {item} · {ticks} т", fill=(255, 255, 120))
    sheet.save(out)
    print(out, sheet.size, ", ".join(s for s, _ in jobs))


if __name__ == "__main__":
    main()

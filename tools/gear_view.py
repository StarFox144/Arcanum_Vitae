"""Просмотр моделей оружия без игры (п. 4.130): python tools/gear_view.py out.png имя [имя …] — спереди, вполоборота,
сбоку и сзади, со светом по нормалям и слоем свечения. Модель — geo/item/<имя>.geo.json, поза покоя."""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image, ImageDraw

RES = pathlib.Path(__file__).resolve().parent.parent / "src" / "main" / "resources" / "assets" / "arcanum"
VIEWS = ((0, 0), (-38, 12), (-78, 8), (180, 0))          # поворот вокруг оружия и наклон, градусы
PX = 9.0                                                 # точек листа на единицу модели


def rot(axis, deg):
    c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
    m = np.eye(3)
    i, j = {"x": (1, 2), "y": (2, 0), "z": (0, 1)}[axis]
    m[i, i] = m[j, j] = c
    m[i, j], m[j, i] = -s, s
    return m


def faces(name, hide=()):
    """Точки граней: место, нормаль, цвет, свечение — в осях рендера (x отражён, как у GeckoLib)."""
    geo = json.loads((RES / f"geo/item/{name}.geo.json").read_text(encoding="utf-8"))["minecraft:geometry"][0]
    tex = np.array(Image.open(RES / f"textures/geo/{name}.png").convert("RGBA")).astype(float)
    glow = np.array(Image.open(RES / f"textures/geo/{name}_glow.png").convert("RGBA")).astype(float)[2 * tex.shape[0]:3 * tex.shape[0]]
    frames, out = {}, []
    for b in geo["bones"]:
        px, py, pz = b.get("pivot", (0, 0, 0))
        rx, ry, rz = b.get("rotation", (0, 0, 0))
        piv, r = np.array([-px, py, pz]), rot("z", rz) @ rot("y", -ry) @ rot("x", -rx)
        m0, t0 = frames.get(b.get("parent"), (np.eye(3), np.zeros(3)))
        frames[b["name"]] = m, t = m0 @ r, m0 @ (piv - r @ piv) + t0
        if any(b["name"].startswith(h) for h in hide):
            continue
        for c in b.get("cubes", ()):
            (x, y, z), (w, h, d) = c["origin"], c["size"]
            x = -x - w
            for side, f in c["uv"].items():
                # левый верхний угол грани для того, кто смотрит на неё снаружи, её право и низ
                o, right, down, nor = {
                    "north": ((x + w, y + h, z), (-w, 0, 0), (0, -h, 0), (0, 0, -1)), "south": ((x, y + h, z + d), (w, 0, 0), (0, -h, 0), (0, 0, 1)),
                    "east": ((x + w, y + h, z + d), (0, 0, -d), (0, -h, 0), (1, 0, 0)), "west": ((x, y + h, z), (0, 0, d), (0, -h, 0), (-1, 0, 0)),
                    "up": ((x + w, y + h, z + d), (-w, 0, 0), (0, 0, -d), (0, 1, 0)), "down": ((x + w, y, z + d), (-w, 0, 0), (0, 0, -d), (0, -1, 0))}[side]
                nu, nv = max(2, int(np.linalg.norm(right) * PX * 1.3) + 1), max(2, int(np.linalg.norm(down) * PX * 1.3) + 1)
                u, v = np.meshgrid((np.arange(nu) + 0.5) / nu, (np.arange(nv) + 0.5) / nv)
                u, v = u.ravel(), v.ravel()
                p = np.array(o) + np.outer(u, right) + np.outer(v, down)
                tx = np.floor(f["uv"][0] + u * f["uv_size"][0] - (1e-6 if f["uv_size"][0] < 0 else 0)).astype(int)
                ty = np.floor(f["uv"][1] + v * f["uv_size"][1] - (1e-6 if f["uv_size"][1] < 0 else 0)).astype(int)
                out.append((p @ m.T + t, np.tile(m @ np.array(nor, float), (len(p), 1)), tex[ty, tx], glow[ty, tx]))
    return [np.concatenate(v) for v in zip(*out)]


def view(data, yaw, pitch, w, h, cx, cy):
    p, n, col, glow = data
    m = rot("x", pitch) @ rot("y", 180 + yaw)
    q, nn = p @ m.T, n @ m.T
    light = np.clip(0.62 + 0.38 * (nn @ np.array([-0.35, 0.75, 0.56])), 0.42, 1.0)
    rgb = np.clip(col[:, :3] * light[:, None] + glow[:, :3] * 0.55, 0, 255)
    ok = (col[:, 3] > 25) & (nn[:, 2] > -0.02)
    x, y = (w / 2 + (q[:, 0] - cx) * PX).astype(int), (h / 2 - (q[:, 1] - cy) * PX).astype(int)
    ok &= (x >= 0) & (x < w) & (y >= 0) & (y < h)
    order = np.argsort(q[ok][:, 2], kind="stable")
    img = np.full((h, w, 3), (92, 98, 108), np.uint8)
    img[y[ok][order], x[ok][order]] = rgb[ok][order].astype(np.uint8)
    return Image.fromarray(img)


def main():
    out, names = sys.argv[1], sys.argv[2:]
    w, h = 300, 560
    sheet = Image.new("RGB", (w * len(VIEWS) * min(3, len(names)), h * -(-len(names) // 3)))
    for i, name in enumerate(names):
        data = faces(name, hide=("pull_1", "pull_2", "pull_3"))
        mid = (data[0].min(0) + data[0].max(0)) / 2
        for j, (yaw, pitch) in enumerate(VIEWS):
            im = view(data, yaw, pitch, w, h, 0 if j else mid[0] * 0, mid[1])
            sheet.paste(im, ((i % 3 * len(VIEWS) + j) * w, i // 3 * h))
        ImageDraw.Draw(sheet).text((i % 3 * len(VIEWS) * w + 4, i // 3 * h + 4), name, fill=(255, 255, 120))
    sheet.save(out)


if __name__ == "__main__":
    main()

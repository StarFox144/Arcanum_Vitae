"""Просмотр блоков без игры (PLAN, п. 4.116), из папки mod:

    python tools/blockview.py КАДР.png wall underside_stone,amber_block      — стенка 4×4 и пол (видны швы и повторы)
    python tools/blockview.py КАДР.png plant glowcap,"veil_roots|tip=true"   — растение или друза с трёх сторон
    python tools/blockview.py КАДР.png tile block/salt_ore,block/star_ore    — текстура плиткой 3×3

Понимает JSON-модели с элементами, наследование и варианты состояний; ванильные модели берёт из клиента в кэше Gradle.
Модели OBJ (приборы) не рисует — для них tools/blender/objview.py."""
import functools
import json
import math
import pathlib
import random
import sys
import zipfile

import numpy as np
from PIL import Image, ImageDraw

R = "src/main/resources/assets/arcanum/"
V = zipfile.ZipFile(next((pathlib.Path.home() / ".gradle/caches/neoformruntime/artifacts").glob("minecraft_*_client.jar")))


def split(n):
    return n.split(":") if ":" in n else ("minecraft", n)

def raw(ns, path):
    if ns == "arcanum":
        return open(R + path, "rb").read()
    return V.read(f"assets/minecraft/{path}")

@functools.lru_cache(None)
def tex(n):
    import io
    ns, p = split(n)
    im = Image.open(io.BytesIO(raw(ns, f"textures/{p}.png"))).convert("RGBA")
    im = im.crop((0, 0, im.width, min(im.width, im.height)))
    return np.asarray(im).astype(float)

@functools.lru_cache(None)
def model(n):
    ns, p = split(n)
    j = json.loads(raw(ns, f"models/{p}.json"))
    t, el = {}, None
    if "parent" in j and not j["parent"].startswith("builtin"):
        pt, el = model(j["parent"])
        t = dict(pt)
    t.update(j.get("textures", {}))
    return t, j.get("elements", el)

def quads(n, xr=0, yr=0):
    t, el = model(n)
    def res(k):
        while k.startswith("#"):
            k = t[k[1:]]
        return k
    out = []
    for e in el or []:
        (x0, y0, z0), (x1, y1, z1) = e["from"], e["to"]
        C = {"north": [(x1, y1, z0), (x1, y0, z0), (x0, y0, z0), (x0, y1, z0)], "south": [(x0, y1, z1), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1)],
             "west": [(x0, y1, z0), (x0, y0, z0), (x0, y0, z1), (x0, y1, z1)], "east": [(x1, y1, z1), (x1, y0, z1), (x1, y0, z0), (x1, y1, z0)],
             "up": [(x0, y1, z0), (x0, y1, z1), (x1, y1, z1), (x1, y1, z0)], "down": [(x0, y0, z1), (x0, y0, z0), (x1, y0, z0), (x1, y0, z1)]}
        D = {"north": (16 - x1, 16 - y1, 16 - x0, 16 - y0), "south": (x0, 16 - y1, x1, 16 - y0), "west": (z0, 16 - y1, z1, 16 - y0),
             "east": (16 - z1, 16 - y1, 16 - z0, 16 - y0), "up": (x0, z0, x1, z1), "down": (x0, 16 - z1, x1, 16 - z0)}
        for f, fc in e["faces"].items():
            p = np.array(C[f], float)
            u0, v0, u1, v1 = fc.get("uv", D[f])
            uv = [(u0, v0), (u0, v1), (u1, v1), (u1, v0)]
            k = fc.get("rotation", 0) // 90
            uv = uv[k:] + uv[:k] if k else uv
            uv = np.array(uv, float)
            if "rotation" in e:
                r = e["rotation"]; o = np.array(r["origin"], float); a = math.radians(r["angle"]); c, s = math.cos(a), math.sin(a)
                q = p - o
                if r.get("rescale"):
                    m = 1 / math.cos(a); sc = np.array([m, m, m]); sc["xyz".index(r["axis"])] = 1; q = q * sc if False else q
                    M = rot(r["axis"], c, s); q = q @ M.T; q = q * sc
                else:
                    q = q @ rot(r["axis"], c, s).T
                p = q + o
            if xr or yr:
                q = p - 8
                a = math.radians(-xr); q = q @ rot("x", math.cos(a), math.sin(a)).T
                a = math.radians(-yr); q = q @ rot("y", math.cos(a), math.sin(a)).T
                p = q + 8
            full = bool(e.get("neoforge_data") or fc.get("neoforge_data"))
            out.append((p / 16, uv / 16, tex(res(fc["texture"])), e.get("shade", True), full))
    return out

def rot(ax, c, s):
    return np.array({"x": [[1, 0, 0], [0, c, -s], [0, s, c]], "y": [[c, 0, s], [0, 1, 0], [-s, 0, c]], "z": [[c, -s, 0], [s, c, 0], [0, 0, 1]]}[ax])

def render(qs, eye, target, size=(420, 420), fov=40, bg=(150, 170, 190), amb=1.0, SS=2):
    W, H = size[0] * SS, size[1] * SS
    img = np.zeros((H, W, 3)); img[:] = bg; zb = np.full((H, W), 1e9)
    eye, target = np.array(eye, float), np.array(target, float)
    f = target - eye; f /= np.linalg.norm(f); r = np.cross(f, [0, 1, 0]); r /= np.linalg.norm(r); u = np.cross(r, f)
    k = H / 2 / math.tan(math.radians(fov / 2))
    trans = []
    for (p, uv, t, shade, full) in qs:
        n = np.cross(p[1] - p[0], p[3] - p[0])
        L = np.linalg.norm(n)
        if L < 1e-9: continue
        n = n / L
        if n @ (eye - p.mean(0)) <= 0: continue
        b = 1.0 if not shade else (n[0] ** 2 * 0.6 + n[2] ** 2 * 0.8 + n[1] ** 2 * (1.0 if n[1] > 0 else 0.5))
        b = 1.0 if full else b * amb
        q = p - eye; cam = np.stack([q @ r, q @ u, q @ f], 1)
        if (cam[:, 2] < 0.05).any(): continue
        sx, sy = W / 2 + cam[:, 0] / cam[:, 2] * k, H / 2 - cam[:, 1] / cam[:, 2] * k
        for tri in ((0, 1, 2), (0, 2, 3)):
            X, Y, Z = sx[list(tri)], sy[list(tri)], cam[list(tri), 2]; T = uv[list(tri)]
            x0, x1 = max(0, int(X.min())), min(W - 1, int(X.max()) + 1); y0, y1 = max(0, int(Y.min())), min(H - 1, int(Y.max()) + 1)
            if x0 > x1 or y0 > y1: continue
            gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + .5, np.arange(y0, y1 + 1) + .5)
            den = (Y[1] - Y[2]) * (X[0] - X[2]) + (X[2] - X[1]) * (Y[0] - Y[2])
            if abs(den) < 1e-9: continue
            a = ((Y[1] - Y[2]) * (gx - X[2]) + (X[2] - X[1]) * (gy - Y[2])) / den
            c = ((Y[2] - Y[0]) * (gx - X[2]) + (X[0] - X[2]) * (gy - Y[2])) / den
            d = 1 - a - c; ins = (a >= -1e-6) & (c >= -1e-6) & (d >= -1e-6)
            iz = a / Z[0] + c / Z[1] + d / Z[2]; z = 1 / np.where(iz == 0, 1e-9, iz)
            uu = (a * T[0, 0] / Z[0] + c * T[1, 0] / Z[1] + d * T[2, 0] / Z[2]) * z; vv = (a * T[0, 1] / Z[0] + c * T[1, 1] / Z[1] + d * T[2, 1] / Z[2]) * z
            th, tw = t.shape[:2]
            px = t[np.clip((vv * th).astype(int), 0, th - 1), np.clip((uu * tw).astype(int), 0, tw - 1)]
            al = px[..., 3]; ok = ins & (z < zb[y0:y1 + 1, x0:x1 + 1]) & (al > 25)
            sub = img[y0:y1 + 1, x0:x1 + 1]; A = np.where(al > 250, 1, al / 255)[..., None]
            sub[ok] = (sub * (1 - A) + px[..., :3] * b * A)[ok]
            zb[y0:y1 + 1, x0:x1 + 1][ok & (al > 250)] = z[ok & (al > 250)]
    return Image.fromarray(np.clip(img, 0, 255).astype("uint8")).resize(size, Image.LANCZOS)

@functools.lru_cache(None)
def variants(block, key=""):
    ns, p = split(block)
    j = json.loads(raw(ns, f"blockstates/{p}.json"))["variants"]
    v = j.get(key) or next((x for k, x in j.items() if key and key in k), None) or next(iter(j.values()))
    return v if isinstance(v, list) else [v]

def put(block, pos, rnd, key=""):
    vs = variants(block, key)
    v = rnd.choices(vs, [x.get("weight", 1) for x in vs])[0]
    return [(p + np.array(pos, float), a, b, c, d) for p, a, b, c, d in quads(v["model"], v.get("x", 0), v.get("y", 0))]

def wall(block, rnd, n=4, floor=None):
    qs = []
    b, _, key = block.partition("|")
    for i in range(n):
        for j in range(n):
            qs += put(b, (i, j, 0), rnd, key)
            if j: qs += put(floor or b, (i, 0, j), rnd, key)
    return qs

def tiles(names, px=240):
    cells = []
    for n in names:
        im = Image.open(R + "textures/" + n + ".png").convert("RGBA")
        im = im.crop((0, 0, im.width, im.width))
        t = Image.new("RGBA", (im.width * 3,) * 2)
        for a in range(3):
            for b in range(3):
                t.paste(im, (a * im.width, b * im.width))
        o = Image.new("RGB", (px, px), (120, 130, 140))
        t = t.resize((px, px), 0)
        o.paste(t, (0, 0), t)
        cells.append((n, o))
    return cells


if __name__ == "__main__":
    out, mode, names = sys.argv[1], sys.argv[2], [x for a in sys.argv[3:] for x in a.split(",")]
    rnd = random.Random(5); cells = []
    if mode == "tile":
        cells, names = tiles(names), []
    for n in names:
        b = n if ":" in n else "arcanum:" + n
        if mode == "wall":
            cells.append((n, render(wall(b, rnd), (3.4, 3.4, 8.4), (2, 1.5, 1), (330, 300), 38)))
        else:
            g, _, key = b.partition("|"); soil = "minecraft:grass_block"
            if "@" in key: key, soil = key.split("@")
            qs = put(g, (0, 0, 0), rnd, key)
            fl = [q for q in quads("minecraft:block/" + soil.split(":")[1]) if True] if soil else []
            fl = [(p + np.array([0, -1, 0]), a, b_, c, d) for p, a, b_, c, d in fl]
            for eye in ((1.5, 1.5, 2.1), (-0.9, 0.65, 1.7), (0.6, 2.4, 0.95)):
                cells.append((n, render(qs + fl, eye, (.5, .42, .5), (300, 300), 38)))
    cols = 5 if mode == "wall" else 6
    w, h = cells[0][1].size; rows = (len(cells) + cols - 1) // cols
    o = Image.new("RGB", (cols * (w + 4), rows * (h + 14)), (40, 40, 46)); d = ImageDraw.Draw(o)
    for i, (n, im) in enumerate(cells):
        x, y = i % cols * (w + 4), i // cols * (h + 14); o.paste(im, (x, y + 12)); d.text((x + 2, y), n, fill=(255, 255, 255))
    o.save(out); print(o.size)

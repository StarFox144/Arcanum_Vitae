"""Лист поз без игры и без Blender (п. 4.118): модель GeckoLib + её анимация по кадрам, за секунды.
    python tools/pose_sheet.py ЛИСТ.png модель анимация 0,0.5,1.0 [углы=20,200] [размер=300] [высота=60] [низ=-4]
Матрицы — как у GeckoLib: x модели отражён, поворот кости Rz·Ry·Rx, x и y ключей с обратным знаком; лицо к камере.
Кости, которых нет в анимации, стоят в привязке (в игре — тоже: их больше никто не ведёт), «ambient» кладётся снизу.
Свет — как в игре (верх 1, перед/зад 0,8, бока 0,6), слой _glow — поверх. Прозрачность не рисуется."""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image, ImageDraw

RES = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/arcanum"
GAMMA = 0.62  # светлее, чем в игре: по тёмному камню позы иначе не прочесть
EASE = {"linear": lambda t: t, "easeInOutSine": lambda t: 0.5 - 0.5 * math.cos(math.pi * t), "easeInQuad": lambda t: t * t,
        "easeOutQuad": lambda t: 1 - (1 - t) ** 2, "easeInOutQuad": lambda t: 2 * t * t if t < 0.5 else 1 - (2 - 2 * t) ** 2 / 2,
        "easeInCubic": lambda t: t ** 3, "easeOutCubic": lambda t: 1 - (1 - t) ** 3, "easeInSine": lambda t: 1 - math.cos(t * math.pi / 2),
        "easeOutSine": lambda t: math.sin(t * math.pi / 2), "easeOutBack": lambda t: 1 + 2.70158 * (t - 1) ** 3 + 1.70158 * (t - 1) ** 2,
        "easeInOutBack": lambda t: ((2 * t) ** 2 * (3.59491 * 2 * t - 2.59491)) / 2 if t < 0.5 else ((2 * t - 2) ** 2 * (3.59491 * (2 * t - 2) + 2.59491) + 2) / 2,
        "easeInOutCubic": lambda t: 4 * t ** 3 if t < 0.5 else 1 - (2 - 2 * t) ** 3 / 2}


def sample(frames, t):
    ks = sorted((float(k), v) for k, v in frames.items())
    if t <= ks[0][0]:
        return np.array(ks[0][1]["vector"], float)
    for (ta, a), (tb, b) in zip(ks, ks[1:]):
        if t <= tb:
            k = EASE[b.get("easing", "linear")]((t - ta) / (tb - ta))
            return np.array(a["vector"], float) * (1 - k) + np.array(b["vector"], float) * k
    return np.array(ks[-1][1]["vector"], float)


def rmat(x, y, z):
    cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
    return (np.array([[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]]) @ np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]])
            @ np.array([[1, 0, 0], [0, cx, -sx], [0, sx, cx]]))


def load(model):
    model, _, skin = model.partition("/")                           # «модель/окрас» — другая текстура той же модели
    g = json.loads((RES / f"geo/entity/{model}.geo.json").read_text(encoding="utf-8"))["minecraft:geometry"][0]
    an = {k.split(".")[-1]: v for k, v in json.loads((RES / f"animations/entity/{model}.animation.json").read_text(encoding="utf-8"))["animations"].items()}
    tex = {"threshold_guardian": "construct_guardian", "threshold_sentinel": "construct_sentinel"}.get(model, skin or model)
    d = RES / "textures/entity"
    im = np.asarray(Image.open(d / f"{tex}.png").convert("RGBA"), float)
    glow = np.asarray(Image.open(d / f"{tex}_glow.png").convert("RGBA"), float) if (d / f"{tex}_glow.png").exists() else np.zeros_like(im)
    return g, an, im, glow


def pose(g, an, name, t):
    """{кость: (M, перенос)} в пикселях модели (x уже отражён)."""
    bones, out = g["bones"], {}
    act, amb = an[name]["bones"], an.get("ambient", {"bones": {}})
    ta = t % amb.get("animation_length", 1)
    for b in bones:
        r, p, s = np.zeros(3), np.zeros(3), np.ones(3)
        for src, tt in ((amb["bones"], ta), (act, t)):
            ch = src.get(b["name"], {})
            if "rotation" in ch:
                r = sample(ch["rotation"], tt)
            if "position" in ch:
                p = sample(ch["position"], tt)
            if "scale" in ch:
                s = sample(ch["scale"], tt)
        r = np.radians(r + np.array(b.get("rotation", (0, 0, 0)), float))
        R = rmat(-r[0], -r[1], r[2]) @ np.diag(s)
        piv = np.array(b["pivot"], float) * (-1, 1, 1)
        M, o = R, piv + p * (-1, 1, 1) - R @ piv
        if "parent" in b:
            PM, po = out[b["parent"]]
            M, o = PM @ M, PM @ o + po
        out[b["name"]] = (M, o)
    return out


def faces(g):
    """(кость, 4 угла (n,3), uv) — u вдоль первого ребра, v вдоль второго."""
    rows = []
    for b in g["bones"]:
        for c in b.get("cubes", []):
            (x, y, z), (w, h, d), e = c["origin"], c["size"], c.get("inflate", 0)
            x0, x1, y0, y1, z0, z1 = -(x + w) - e, -x + e, y - e, y + h + e, z - e, z + d + e
            q = {"north": ((x1, y1, z0), (x0, y1, z0), (x1, y0, z0)), "south": ((x0, y1, z1), (x1, y1, z1), (x0, y0, z1)),
                 "west": ((x0, y1, z0), (x0, y1, z1), (x0, y0, z0)), "east": ((x1, y1, z1), (x1, y1, z0), (x1, y0, z1)),
                 "up": ((x1, y1, z1), (x0, y1, z1), (x1, y1, z0)), "down": ((x1, y0, z0), (x0, y0, z0), (x1, y0, z1))}
            for k, f in c["uv"].items():
                rows.append((b["name"], np.array(q[k], float), f["uv"], f["uv_size"]))
    return rows


def draw(g, rows, tex, glow, P, yaw, size, height, low, pitch=8, cx=0.0, alpha=False):
    """cx — что по ширине считать серединой; alpha — вернуть RGBA с прозрачным фоном (портреты фамильяров)."""
    k = size / height
    W, H = size, size
    img, zb = np.full((H, W, 3), (92, 108, 128), float), np.full((H, W), 1e9)
    a, b = math.radians(180 + yaw), math.radians(pitch)
    view = np.array([[1, 0, 0], [0, math.cos(b), -math.sin(b)], [0, math.sin(b), math.cos(b)]]) @ np.array(
        [[math.cos(a), 0, math.sin(a)], [0, 1, 0], [-math.sin(a), 0, math.cos(a)]])
    th, tw = tex.shape[:2]
    fu, fv = tw / g["description"]["texture_width"], th / g["description"]["texture_height"]  # текстура бывает крупнее разметки
    for bone, q, uv, us in rows:
        M, o = P[bone]
        if abs(np.linalg.det(M)) < 1e-7:
            continue
        w = q @ M.T + o
        n = np.cross(w[1] - w[0], w[2] - w[0])
        ln = np.linalg.norm(n)
        if ln < 1e-9:
            continue
        n /= ln
        light = min(1.0, abs(n[1]) * (1.0 if n[1] != 0 else 0) + n[2] ** 2 * 0.8 + n[0] ** 2 * 0.6 + 0.02)
        v = w @ view.T
        px, py, pz = (v[:, 0] - cx) * k + W / 2, H - (v[:, 1] - low) * k, -v[:, 2] * k
        e1, e2 = (px[1] - px[0], py[1] - py[0]), (px[2] - px[0], py[2] - py[0])
        det = e1[0] * e2[1] - e1[1] * e2[0]
        if abs(det) < 1e-6:
            continue
        xs, ys = (px[0], px[1], px[2], px[1] + e2[0]), (py[0], py[1], py[2], py[1] + e2[1])
        ax, bx, ay, by = max(0, int(min(xs))), min(W, int(max(xs)) + 1), max(0, int(min(ys))), min(H, int(max(ys)) + 1)
        if ax >= bx or ay >= by:
            continue
        gx, gy = np.meshgrid(np.arange(ax, bx) + 0.5 - px[0], np.arange(ay, by) + 0.5 - py[0])
        s, t = (gx * e2[1] - gy * e2[0]) / det, (gy * e1[0] - gx * e1[1]) / det
        z = pz[0] + s * (pz[1] - pz[0]) + t * (pz[2] - pz[0])
        ok = (s >= 0) & (s < 1) & (t >= 0) & (t < 1) & (z < zb[ay:by, ax:bx])
        if not ok.any():
            continue
        u = np.clip(((uv[0] + s[ok] * us[0]) * fu).astype(int), 0, tw - 1)
        vv = np.clip(np.floor((uv[1] + t[ok] * us[1]) * fv).astype(int), 0, th - 1)
        c, gl = tex[vv, u], glow[vv, u]
        vis = c[:, 3] > 25
        iy, ix = np.nonzero(ok)
        iy, ix = iy[vis] + ay, ix[vis] + ax
        img[iy, ix] = np.maximum(c[vis, :3] * light, 0) + gl[vis, :3] * (gl[vis, 3:] / 255) * 0.8
        zb[iy, ix] = z[ok][vis]
    out = (255 * (np.clip(img, 0, 255) / 255) ** GAMMA).astype("uint8")
    return Image.fromarray(np.dstack([out, np.where(zb < 1e9, 255, 0).astype("uint8")]) if alpha else out)


def main():
    out, model, name, times = sys.argv[1:5]
    opt = dict(a.split("=") for a in sys.argv[5:])
    yaws = [float(v) for v in opt.get("углы", opt.get("yaw", "25")).split(",")]
    size, height, low = int(opt.get("размер", opt.get("size", 300))), float(opt.get("высота", opt.get("h", 60))), float(opt.get("низ", opt.get("low", -4)))
    g, an, tex, glow = load(model)
    rows = faces(g)
    ts = [float(t) for t in times.split(",")]
    cols = min(len(ts), int(opt.get("cols", 7)))
    n = math.ceil(len(ts) / cols)
    sheet = Image.new("RGB", (cols * size, n * len(yaws) * size))
    d = ImageDraw.Draw(sheet)
    for i, t in enumerate(ts):
        P = pose(g, an, name, t)
        for j, y in enumerate(yaws):
            x0, y0 = i % cols * size, (i // cols * len(yaws) + j) * size
            sheet.paste(draw(g, rows, tex, glow, P, y, size, height, low), (x0, y0))
            d.line((x0, y0 + size + low * size / height, x0 + size, y0 + size + low * size / height), fill=(150, 160, 175))
            d.text((x0 + 4, y0 + 3), f"{name} {t:.2f}", fill=(255, 255, 160))
    sheet.save(out)
    print(out, sheet.size)


if __name__ == "__main__":
    main()

"""Оболочки големов (п. 4.113): блок golem_shell_<материал> — тот же голем, что из него оживёт, но спит.

Берёт модель и запечённую текстуру голема (models/entity, textures/entity — после GenArt и entity_ao), сажает его в позу
GOLEM_SIT из GenGeo (с неё же начинается анимация пробуждения), закрывает глаза, убирает вещи ядер и сам камень — остаётся
тёмное гнездо. Пишет OBJ, сжатую текстуру (только видимые грани) и отдельный камень ядра: он красится цветом ядра
(tintindex 0) и появляется, когда ядро вставлено (multipart по свойству core).

Запуск из mod/:  python tools/GenShells.py [материал …]
"""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from GenGeo import GOLEM_MATS, GOLEM_SIT  # noqa: E402

RES = pathlib.Path("src/main/resources/assets/arcanum")
PARTICLE = {"straw": "minecraft:block/hay_block_side", "clay": "minecraft:block/clay", "wood": "minecraft:block/oak_planks", "stone": "minecraft:block/stone",
            "iron": "minecraft:block/iron_block", "starsilver": "arcanum:block/golem_shell_starsilver", "ether_steel": "arcanum:block/golem_shell_ether_steel"}
SKIP = ("kit_", "held", "tool", "orbit")     # вещи ядер — нет; искры и камешки спящего не кружат
# углы грани кубика и её остров в развёртке коробки — как ModelPart.Cube
FACES = [((5, 4, 0, 1), "down"), ((2, 3, 7, 6), "up"), ((0, 4, 7, 3), "west"), ((1, 0, 3, 2), "north"), ((5, 1, 2, 6), "east"), ((4, 5, 6, 7), "south")]


def islands(c):
    u, w = c["uv"]
    dx, dy, dz = (math.ceil(s - 1e-9) for s in c["size"])
    f4, f5, f6, f7, f8, f9 = u, u + dz, u + dz + dx, u + dz + 2 * dx, u + 2 * dz + dx, u + 2 * dz + 2 * dx
    a, b, d = w, w + dz, w + dz + dy
    return [(f5, a, f6, b), (f6, b, f7, a), (f4, b, f5, d), (f5, b, f6, d), (f6, b, f8, d), (f8, b, f9, d)]


def rot(r):
    x, y, z = (math.radians(a) for a in r)
    X = np.array([[1, 0, 0], [0, math.cos(x), -math.sin(x)], [0, math.sin(x), math.cos(x)]])
    Y = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    Z = np.array([[math.cos(z), -math.sin(z), 0], [math.sin(z), math.cos(z), 0], [0, 0, 1]])
    return Z @ Y @ X


def hidden(i, axis, side, boxes):
    """Грань целиком внутри соседних кубиков той же кости — в блоке её не видно никогда."""
    lo, hi = boxes[i]
    a, b = [k for k in range(3) if k != axis]
    # точно, а не выборкой: середины всех клеток между краями соседей (редкая сетка теряла открытую полоску у края — дыры)
    mids = []
    for k in (a, b):
        cut = np.unique(np.clip([lo[k], hi[k]] + [v for l, h in boxes for v in (l[k], h[k])], lo[k], hi[k]))
        cut = cut[np.append(True, np.diff(cut) > 1e-3)]
        mids.append((cut[1:] + cut[:-1]) / 2 if len(cut) > 1 else np.array([(lo[k] + hi[k]) / 2]))
    A, B = np.meshgrid(*mids, indexing="ij")
    P = np.empty((A.size, 3))
    P[:, a], P[:, b] = A.ravel(), B.ravel()
    P[:, axis] = (hi if side > 0 else lo)[axis] + side * 0.03
    cover = np.zeros(len(P), bool)
    for j, (l, h) in enumerate(boxes):
        if j != i:
            cover |= ((P > l) & (P < h)).all(axis=1)
    return cover.all()


def build(mat):
    name = f"golem_{mat}"
    data = json.loads((RES / "models" / "entity" / f"{name}.json").read_text(encoding="utf-8"))
    img = np.asarray(Image.open(RES / "textures" / "entity" / f"{name}.png").convert("RGBA")).copy()
    k = img.shape[1] // data["texture"][0]
    quads, gem = [], []     # (4 точки в пикселях блока, вырез текстуры, затемнить)

    def walk(p, M, at):
        n = p["name"]
        if n.startswith(SKIP[0]) or n in SKIP[1:]:
            return
        pose = GOLEM_SIT.get(n, {})
        R = M @ rot(np.array(p.get("rotation", [0, 0, 0])) + np.array(pose.get("rot", (0, 0, 0))))
        o = at + M @ (np.array(p["pivot"], float) + np.array(pose.get("pos", (0, 0, 0)), float))
        if n.startswith("blink_"):      # веки сомкнуты: глаз со всем, что в нём, сплюснут в чёрточку
            R = R @ np.diag([1, 0.06, 1])
        cubes = p.get("cubes", [])
        boxes = [(np.array(c["origin"], float) - c.get("inflate", 0), np.array(c["origin"], float) + np.array(c["size"], float) + c.get("inflate", 0)) for c in cubes]
        for i, c in enumerate(cubes):
            (x0, y0, z0), (x1, y1, z1) = boxes[i]
            v = [(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)]
            mid = o + R @ ((boxes[i][0] + boxes[i][1]) / 2)
            for ((idx, face), (u1, v1, u2, v2)), (axis, side) in zip(zip(FACES, islands(c)), ((1, -1), (1, 1), (0, -1), (2, -1), (0, 1), (2, 1))):
                if hidden(i, axis, side, boxes):
                    continue
                pts = [o + R @ np.array(v[q], float) for q in idx]
                uv = [(1, 0), (0, 0), (0, 1), (1, 1)]
                nrm = np.cross(pts[1] - pts[0], pts[2] - pts[1])
                if nrm @ ((pts[0] + pts[2]) / 2 - mid) < 0:
                    pts, uv = pts[::-1], uv[::-1]
                tile = img[min(v1, v2) * k:max(v1, v2) * k, u1 * k:u2 * k]
                if v1 > v2:
                    tile = tile[::-1]
                if tile.size == 0:
                    continue
                (quads if n != "core" else gem).append((pts, uv, tile, n))
        for ch in p.get("children", []):
            walk(ch, R, o)
    for p in data["parts"]:
        walk(p, np.eye(3), np.zeros(3))

    def block(p):   # модель (y вниз, лицо на −z) → блок лицом на север
        return (8 - p[0]) / 16, (24 - p[1]) / 16, (8 + p[2]) / 16
    # пустое гнездо: камень тёмный и чуть меньше; светящийся — на его месте отдельной моделью
    c0 = np.mean([p for pts, *_ in gem for p in pts], axis=0)
    dark = []
    for pts, uv, tile, n in gem:
        t = tile.copy()
        t[..., :3] = (t[..., :3].astype(float).mean(axis=2, keepdims=True) * 0.16 + np.array([10, 9, 14])).astype(np.uint8)
        dark.append(([c0 + (p - c0) * 0.9 for p in pts], uv, t, n))
    allq = quads + dark
    # упаковка видимых граней полками; поле в 1 тексель повторяет край — мип-уровни атласа не подмешивают соседа
    order = sorted(range(len(allq)), key=lambda i: (-allq[i][2].shape[0], -allq[i][2].shape[1]))
    area = sum((q[2].shape[0] + 2) * (q[2].shape[1] + 2) for q in allq)
    W = 256 if area < 256 * 250 else 512
    x = y = shelf = 0
    at = {}
    for i in order:
        h, w = allq[i][2].shape[0] + 2, allq[i][2].shape[1] + 2
        if x + w > W:
            x, y, shelf = 0, y + shelf, 0
        at[i] = (x + 1, y + 1)
        x, shelf = x + w, max(shelf, h)
    H = 2 ** math.ceil(math.log2(y + shelf))
    tex = np.zeros((H, W, 4), np.uint8)
    for i, (tx, ty) in at.items():
        t = allq[i][2]
        tex[ty - 1:ty + t.shape[0] + 1, tx - 1:tx + t.shape[1] + 1] = np.pad(t, ((1, 1), (1, 1), (0, 0)), mode="edge")
    base = f"golem_shell_{mat}"
    Image.fromarray(tex, "RGBA").save(RES / "textures" / "block" / "baked" / f"{base}.png")
    out = [f"# {base}: tools/GenShells.py (п. 4.113)", f"mtllib {base}.mtl", f"o {base}"]
    nv = 0
    for i, (pts, uv, t, _) in enumerate(allq):
        tx, ty = at[i]
        out += ["v %.4f %.4f %.4f" % block(p) for p in pts]
        out += ["vt %.5f %.5f" % ((tx + a * t.shape[1]) / W, 1 - (ty + b * t.shape[0]) / H) for a, b in uv]
        # точки 1, 2, 3, 4 обходят грань снаружи; отражение по x и y сохраняет обход
        out += (["usemtl baked"] if i == 0 else []) + ["f " + " ".join(f"{nv + j}/{nv + j}" for j in range(1, 5))]
        nv += 4
    M = RES / "models" / "block"
    (M / f"{base}.obj").write_text("\n".join(out) + "\n", encoding="utf-8", newline="\n")
    (M / f"{base}.mtl").write_text(f"# {base}: tools/GenShells.py (п. 4.113)\nnewmtl baked\nKd 1 1 1\nKa 0 0 0\nmap_Kd #baked\n", encoding="utf-8", newline="\n")
    show = {"gui": {"rotation": [14, 206, 0], "translation": [0, -1.6, 0], "scale": [0.72] * 3}, "ground": {"translation": [0, 2, 0], "scale": [0.3] * 3},
            "fixed": {"translation": [0, -1.5, 0], "scale": [0.6] * 3},
            "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.36] * 3},
            "firstperson_righthand": {"rotation": [0, 225, 0], "translation": [0, 0.5, 0], "scale": [0.38] * 3},
            "firstperson_lefthand": {"rotation": [0, 135, 0], "translation": [0, 0.5, 0], "scale": [0.38] * 3}}
    write(M / f"{base}.json", {"parent": "minecraft:block/block", "loader": "neoforge:obj", "model": f"arcanum:models/block/{base}.obj", "flip_v": True,
                               "emissive_ambient": False, "render_type": "minecraft:cutout",
                               "textures": {"baked": f"arcanum:block/baked/{base}", "particle": PARTICLE[mat]}, "display": show})
    # камень ядра: проекция на общий круглый блик, полная яркость, цвет — BlockColor
    core = f"golem_shell_core_{mat}"
    P = np.array([p for pts, *_ in gem for p in pts])
    lo, hi = P.min(axis=0), P.max(axis=0)
    out = [f"# {core}: tools/GenShells.py (п. 4.113)", f"mtllib {core}.mtl", f"o {core}"]
    for i, (pts, _, t, _) in enumerate(gem):
        q = [c0 + (p - c0) * 1.02 for p in pts]
        out += ["v %.4f %.4f %.4f" % block(p) for p in q]
        out += ["vt %.5f %.5f" % (0.03 + 0.94 * (hi[0] - p[0]) / (hi[0] - lo[0]), 0.03 + 0.94 * (hi[1] - p[1]) / (hi[1] - lo[1])) for p in pts]
        out += (["usemtl core"] if i == 0 else []) + ["f " + " ".join(f"{4 * i + j}/{4 * i + j}" for j in range(1, 5))]
    (M / f"{core}.obj").write_text("\n".join(out) + "\n", encoding="utf-8", newline="\n")
    (M / f"{core}.mtl").write_text(f"# {core}: tools/GenShells.py (п. 4.113)\nnewmtl core\nKd 1 1 1\nKa 1 1 1\nneoforge_TintIndex 0\nmap_Kd #core\n", encoding="utf-8", newline="\n")
    write(M / f"{core}.json", {"loader": "neoforge:obj", "model": f"arcanum:models/block/{core}.obj", "flip_v": True, "emissive_ambient": True,
                               "textures": {"core": "arcanum:block/golem_shell_core", "particle": "arcanum:block/golem_shell_core"}})
    write(RES / "models" / "item" / f"{base}.json", {"parent": f"arcanum:block/{base}"})
    turns = {"north": 0, "east": 90, "south": 180, "west": 270}
    parts = []
    for f, a in turns.items():
        y = {"y": a} if a else {}
        parts += [{"when": {"facing": f}, "apply": {"model": f"arcanum:block/{base}"} | y},
                  {"when": {"facing": f, "core": "|".join(str(i) for i in range(1, 9))}, "apply": {"model": f"arcanum:block/{core}"} | y}]
    write(RES / "blockstates" / f"{base}.json", {"multipart": parts})
    ys = [block(p)[1] * 16 for pts, *_ in quads for p in pts]
    xs = [block(p)[0] * 16 for pts, *_ in quads for p in pts]
    zs = [block(p)[2] * 16 for pts, *_ in quads for p in pts]
    print(f"{base}: граней {len(allq)}, текстура {W}×{H}, габарит x {min(xs):.1f}…{max(xs):.1f}, y {min(ys):.1f}…{max(ys):.1f}, z {min(zs):.1f}…{max(zs):.1f}")


def write(path, obj):
    path.write_text(json.dumps(obj, indent=1, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def core_texture():
    """Общий камень: светлая линза с глубиной по краям и бликом; цвет даёт ядро."""
    n = 16
    y, x = (np.mgrid[0:n, 0:n] + 0.5) / n * 2 - 1
    r = np.hypot(x, y)
    v = 0.62 + 0.38 * np.clip(1 - r, 0, 1) + 0.14 * (y > 0.1) * np.clip(1.1 - r, 0, 1) - 0.12 * (r > 0.86)
    v = np.maximum(v, 1.0 * (np.hypot(x + 0.36, y + 0.42) < 0.2))
    a = np.empty((n, n, 4), np.uint8)
    a[..., :3] = (np.clip(np.round(v * 12) / 12, 0, 1) * 255).astype(np.uint8)[..., None]
    a[..., 3] = 255
    Image.fromarray(a, "RGBA").save(RES / "textures" / "block" / "golem_shell_core.png")


if __name__ == "__main__":
    core_texture()
    for m in sys.argv[1:] or GOLEM_MATS:
        build(m)

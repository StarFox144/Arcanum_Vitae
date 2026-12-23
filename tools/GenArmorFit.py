"""Окна шлемов (п. 4.122): какие клетки внешнего слоя скина видны в проёме каждого шлема мода.

Запуск из mod/ после GenGeo:  python tools/GenArmorFit.py
Читает geo/armor/*.geo.json, пишет assets/arcanum/armor_fit.json — его рисует client/SkinDetails.java.
Клетка — пиксель второго слоя головы (коробка 9×9×9 вокруг головы 8×8×8). Луч снаружи через клетку:
  «.» — открыта, рисуется; «#» — броня перед слоем; «o» — броня между головой и слоем (слой торчал бы сквозь неё).
Столбцы — в порядке развёртки скина: right — сзади наперёд, front — справа налево, left — спереди назад, back — слева направо.
Повёрнутые части (рога, перья) не учитываются: лица они не закрывают.
"""
import glob
import json
import os

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "arcanum")
HAT, HEAD = 4.5, 4.0


def head_boxes(path):
    """Коробки костей под armorHead без повёрнутых и без тени капюшона (она полупрозрачна)."""
    geo = json.load(open(path, encoding="utf-8"))["minecraft:geometry"][0]
    bones = {b["name"]: b for b in geo["bones"]}
    out = []
    for name, bone in bones.items():
        chain = [name]
        while bones[chain[-1]].get("parent"):
            chain.append(bones[chain[-1]]["parent"])
        if "armorHead" not in chain or "face_shade" in chain or any(any(bones[n].get("rotation", ())) for n in chain):
            continue
        for c in bone.get("cubes", []):
            if not any(c.get("rotation", ())):
                out.append((c["origin"], [o + s for o, s in zip(c["origin"], c["size"])]))
    return out


def window(boxes, axis, sign):
    """8 рядов по 8 клеток; столбцы — по возрастанию второй оси."""
    across = 0 if axis == 2 else 2
    rows = []
    for r in range(8):
        y = 32.5 - (r + 0.5) * 9 / 8
        row = ""
        for k in range(8):
            u = -HAT + (k + 0.5) * 9 / 8
            far = max((hi[axis] if sign > 0 else -lo[axis] for lo, hi in boxes
                       if lo[across] <= u <= hi[across] and lo[1] <= y <= hi[1]), default=0)
            row += "#" if far > HAT + 0.02 else "o" if far > HEAD else "."
        rows.append(row)
    return rows


def windows():
    out = {}
    for path in sorted(glob.glob(os.path.join(ROOT, "geo", "armor", "*.geo.json"))):
        boxes = head_boxes(path)
        if boxes:
            out[os.path.basename(path)[:-len(".geo.json")]] = {
                "right": [r[::-1] for r in window(boxes, 0, -1)],
                "front": window(boxes, 2, -1),
                "left": window(boxes, 0, 1),
                "back": [r[::-1] for r in window(boxes, 2, 1)],
            }
    return out


if __name__ == "__main__":
    data = windows()
    with open(os.path.join(ROOT, "armor_fit.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, indent=2)
        f.write("\n")
    for name, w in data.items():
        print(name, "открыто клеток:", {s: sum(r.count(".") for r in rows) for s, rows in w.items()})

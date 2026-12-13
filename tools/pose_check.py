"""Расчёт поз моделей GenArt (п. 4.91): где оказываются предмет, рот и т. п. при заданных поворотах костей, и подбор
поворота кости предмета под нужное направление. Поворот кости = bind + ключ анимации; матрица Rz(−z)·Ry(y)·Rx(−x)
(проверено на снимках: x −90 — опущенная рука вперёд). Пример:
    v = Voice("herald"); v.at("horn", (-5.3, 10.6, 5.1), {"arm_r": (-80, -30, 10), "horn": (132, -52, 0)})
    solve_item(v, "lyre", (0, 1, 0), (0, 1, 0), {"arm_l": (-150, 0, 20)})"""
import math
import sys

import numpy as np

sys.path.insert(0, str(__import__("pathlib").Path(__file__).resolve().parent))
import GenArt as G  # noqa: E402


def _rx(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[1, 0, 0], [0, c, -s], [0, s, c]])


def _ry(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])


def _rz(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])


def R(rot):
    x, y, z = (math.radians(v) for v in rot)
    return _rz(-z) @ _ry(y) @ _rx(-x)


def find(gps, name, chain=()):
    for g in gps:
        if g.name == name:
            return chain + (g,)
        r = find(g.children, name, chain + (g,))
        if r:
            return r
    return None


class Voice:
    """Модель голоса Хора (или любые части: Voice(parts=[...]) — список GP)."""

    def __init__(self, voice=None, parts=None):
        self.parts = parts if parts is not None else G.voice_parts(voice)

    def frame(self, bone, rots):
        """(матрица, перенос) кости: точка p (в bind-координатах кости) → M @ p + t."""
        chain = find(self.parts, bone)
        M, t = np.eye(3), np.zeros(3)
        for g in chain:  # от корня к кости: x_world = Mp(piv + Rg (p − piv)) + tp
            rot = tuple(b + a for b, a in zip(g.rot, rots.get(g.name, (0, 0, 0))))
            piv = np.array(g.pivot, float)
            Rg = R(rot)
            t = M @ (piv - Rg @ piv) + t
            M = M @ Rg
        return M, t

    def at(self, bone, p, rots):
        M, t = self.frame(bone, rots)
        return M @ np.array(p, float) + t

    def axis(self, bone, v, rots):
        M, _ = self.frame(bone, rots)
        return M @ np.array(v, float)


def solve_item(voice, bone, local_axis, target, rots, xr=range(-180, 181, 2), yr=(0,), zr=range(-90, 91, 2)):
    """Повороты кости предмета (x, y, z), при которых её ось local_axis смотрит в мир по target."""
    target = np.array(target, float) / np.linalg.norm(target)
    best = None
    for x in xr:
        for y in yr:
            for z in zr:
                r = dict(rots)
                r[bone] = (x, y, z)
                d = voice.axis(bone, local_axis, r)
                err = 1 - float(d @ target)
                if best is None or err < best[0]:
                    best = (err, (x, y, z))
    return best


def elev(d):
    d = np.asarray(d, float)
    return math.degrees(math.atan2(d[1], math.hypot(d[0], d[2])))

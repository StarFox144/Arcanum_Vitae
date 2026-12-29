"""Логотип мода (п. 4.166): баннер для списка модов (logo.png в корне jar) и квадратный значок для страницы мода.

Рисуется в мелкой сетке и увеличивается без сглаживания — как всё в игре. Запуск из mod/: python tools/GenLogo.py [папка]
"""
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ITEMS = Path("src/main/resources/assets/arcanum/textures/item")
FONT = "C:/Windows/Fonts/georgiab.ttf"
GOLD = [(255, 244, 196), (247, 206, 110), (206, 140, 52), (142, 84, 34)]
INK = (24, 14, 40)


def night(w, h, cx, cy, seed=5):
    """Лиловая ночь Изнанки: свет из точки (cx, cy), крупное зерно, звёзды."""
    rng = np.random.default_rng(seed)
    y, x = np.mgrid[0:h, 0:w].astype(float)
    d = np.hypot((x - cx) / w * 1.5, (y - cy) / h * 0.9)
    g = np.clip(1 - d * 1.25, 0, 1) ** 1.6
    noise = np.kron(rng.random((h // 4 + 1, w // 4 + 1)), np.ones((4, 4)))[:h, :w]
    g = np.clip(g + (noise - 0.5) * 0.05, 0, 1)
    lo, mid, hi = np.array([20, 13, 38.]), np.array([66, 40, 110.]), np.array([146, 104, 206.])
    g = np.round(g * 14) / 14
    c = np.where(g[..., None] < 0.5, lo + (mid - lo) * g[..., None] * 2, mid + (hi - mid) * (g[..., None] * 2 - 1))
    im = Image.fromarray(np.clip(c, 0, 255).astype("uint8")).convert("RGBA")
    px = im.load()
    for _ in range(w * h // 260):
        a, b = int(rng.integers(0, w)), int(rng.integers(0, h))
        v = int(rng.integers(120, 235))
        px[a, b] = (v, v - 12, 255, 255)
    return im


def title(text, size, spacing=1):
    """Строка с золотом сверху вниз, тёмной обводкой и тенью; буквы без сглаживания."""
    font = ImageFont.truetype(FONT, size)
    widths = [font.getbbox(c)[2] if c != " " else size // 3 for c in text]
    w, h = sum(widths) + spacing * (len(text) - 1), size + size // 3
    mask = Image.new("1", (w + 4, h + 4))
    d = ImageDraw.Draw(mask)
    d.fontmode = "1"
    x = 2
    for c, cw in zip(text, widths):
        d.text((x, 2), c, 1, font=font)
        x += cw + spacing
    m = np.array(mask)
    ys = np.where(m.any(1))[0]
    m = m[max(0, ys[0] - 2):ys[-1] + 4]
    H, W = m.shape
    pad = lambda a, dx, dy: np.roll(np.roll(a, dy, 0), dx, 1)
    ring = np.zeros_like(m)
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            ring |= pad(m, dx, dy)
    ring |= pad(ring, 0, 1)
    out = np.zeros((H, W, 4), "uint8")
    out[ring] = (*INK, 255)
    y0, y1 = ys[0] - max(0, ys[0] - 2), H - 4
    for yy in range(H):
        k = min(1, max(0, (yy - y0) / max(1, y1 - y0))) * (len(GOLD) - 1)
        i = min(len(GOLD) - 2, int(k))
        col = [round(GOLD[i][j] + (GOLD[i + 1][j] - GOLD[i][j]) * (k - i)) for j in range(3)]
        out[yy][m[yy]] = (*col, 255)
    top = m & ~pad(m, 0, 1)
    out[top] = (255, 252, 226, 255)
    return Image.fromarray(out)


def icon(name, scale):
    im = Image.open(ITEMS / f"{name}.png").convert("RGBA")
    im = im.crop((0, 0, im.width, im.width))
    return im.resize((im.width * scale, im.width * scale), 0)


def glow(im, at, r, color, k):
    """Мягкое сияние ступенями: круг света под предметом."""
    a = np.array(im).astype(float)
    y, x = np.mgrid[0:im.height, 0:im.width]
    g = np.clip(1 - np.hypot(x - at[0], y - at[1]) / r, 0, 1) ** 1.5
    g = np.round(g * 10) / 10 * k
    a[..., :3] += (np.array(color) - a[..., :3]) * g[..., None]
    return Image.fromarray(np.clip(a, 0, 255).astype("uint8"))


def banner():
    im = night(320, 80, 44, 40)
    im = glow(im, (44, 40), 44, (232, 204, 255), 0.65)
    im.alpha_composite(icon("guide_book", 2), (12, 8))
    t = title("ARCANUM VITAE", 21, 1)
    im.alpha_composite(t, (82 + (230 - t.width) // 2, 40 - t.height // 2))
    return im.resize((640, 160), 0)


def square():
    im = night(128, 128, 64, 52, 9)
    im = glow(im, (64, 50), 58, (232, 204, 255), 0.7)
    im.alpha_composite(icon("guide_book", 3), (16, -4))
    for k, text in enumerate(("ARCANUM", "VITAE")):
        t = title(text, 18, 1)
        im.alpha_composite(t, (64 - t.width // 2, 88 + 18 * k))
    return im.resize((512, 512), 0)


if __name__ == "__main__":
    out = Path(sys.argv[1]) if len(sys.argv) > 1 else None
    (out / "logo.png" if out else Path("src/main/resources/logo.png")).parent.mkdir(parents=True, exist_ok=True)
    banner().convert("RGB").save(out / "logo.png" if out else "src/main/resources/logo.png", optimize=True)
    square().convert("RGB").save(out / "icon.png" if out else "docs/icon.png", optimize=True)

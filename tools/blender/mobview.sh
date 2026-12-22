#!/bin/bash
# Быстрый просмотр мобов без запуска игры (п. 4.103): рендер в Blender и лист «строка на моба, 4 ракурса».
# Запуск из mod/:  bash tools/blender/mobview.sh ПАПКА моб[:скин],моб2,...
# Переменные: BLENDER (путь к blender.exe), PY (python с Pillow), HIDE=часть;часть (спрятать части), MC=1 (свет игры),
# BODY=1 (манекен под бронёй, п. 4.115), FLOAT=1 (показать парящие детали).
set -e
cd "$(dirname "$0")/../.."
BLENDER=${BLENDER:-../tools/blender-4.5.16-windows-x64/blender.exe}
PY=${PY:-python}
OUT=$1 MOBS=$2 "$BLENDER" --background --factory-startup --python tools/blender/mobview.py 2>&1 | grep -E "MOBVIEW|Error|Traceback" | cut -c1-300
"$PY" - "$1" "$2" <<'EOF'
import sys, pathlib
from PIL import Image
out = pathlib.Path(sys.argv[1])
rows = [spec.partition(":")[2] or spec.partition(":")[0] for spec in sys.argv[2].split(",")]
S = 400
sheet = Image.new("RGB", (S * 4, S * len(rows)), (40, 40, 40))
for r, skin in enumerate(rows):
    for c, tag in enumerate(("f34", "side", "b34", "front")):
        p = out / f"{skin}_{tag}.png"
        if p.exists():
            sheet.paste(Image.open(p).convert("RGB").resize((S, S), Image.LANCZOS), (c * S, r * S))
sheet.save(out / "sheet.png")
print("sheet", sheet.size)
EOF

"""Сборка моделей из Blender (п. 4.44).

  tools/blender-4.5.16-windows-x64/blender.exe --background --factory-startup --python tools/blender/build.py -- crucible

Без имён собирает все модели из MODELS. Каждая модель — модуль tools/blender/<имя>.py с функцией run().
Список моделей, которые делает Blender, лежит в tools/blender/models.txt — GenArt такие JSON-модели не пишет.
"""
import importlib
import pathlib
import sys

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

MODELS = ["voxel", "entity_ao"]  # броня с п. 4.51 — на GeckoLib (GenArt → GenGeo), armor.py в legacy


def main():
    args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    for name in args or MODELS:
        import arcanum_blender as ab
        ab._clear_scene()
        mod = importlib.import_module(name)
        print("ARCANUM", mod.run(), flush=True)
    print("ARCANUM done", flush=True)


main()

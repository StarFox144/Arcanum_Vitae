"""Запечь только названные модели (п. 4.106), без пересборки всех:
ONLY=crucible,distiller <blender> --background --factory-startup --python tools/blender/voxel_only.py
AO=1 — тени моделей GeckoLib (entity_ao: мобы, оружие и инструменты из tools/geo_src, п. 4.107):
AO=1 ONLY=ether_steel_sword <blender> --background --factory-startup --python tools/blender/voxel_only.py
(build.py -- voxel имя воспринимает имена как модули и перезапекает всё.)"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import arcanum_blender as ab  # noqa: E402

ab._clear_scene()
only = set(os.environ["ONLY"].split(","))
if os.environ.get("AO") == "1":
    import entity_ao  # noqa: E402
    print("ARCANUM", entity_ao.run(only=only), flush=True)
else:
    import voxel  # noqa: E402
    print("ARCANUM", voxel.run(only=only), flush=True)

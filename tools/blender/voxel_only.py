"""Запечь только названные модели (п. 4.106), без пересборки всех:
ONLY=crucible,distiller <blender> --background --factory-startup --python tools/blender/voxel_only.py
(build.py -- voxel имя воспринимает имена как модули и перезапекает всё.)"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import arcanum_blender as ab  # noqa: E402
import voxel  # noqa: E402

ab._clear_scene()
print("ARCANUM", voxel.run(only=set(os.environ["ONLY"].split(","))), flush=True)

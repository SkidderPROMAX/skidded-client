"""Run by convert.py inside Blender, without a window: FBX -> GLB (skeleton and animations, no superfluous mesh).

    blender -b --factory-startup --python blender_fbx_to_glb.py -- input.fbx output.glb

This file is only for Blender (bpy module); convert.py reads it as text and never imports it.
"""
import sys

import bpy

args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
if len(args) != 2:
    raise SystemExit("usage: blender -b --python blender_fbx_to_glb.py -- input.fbx output.glb")
src, dst = args

bpy.ops.wm.read_factory_settings(use_empty=True)
# Blender 4.2+ reads the FBX with its native importer (wm.fbx_import); the old add-on (import_scene.fbx) is the fallback.
if hasattr(bpy.ops.wm, "fbx_import"):
    bpy.ops.wm.fbx_import(filepath=src, use_anim=True)
else:
    bpy.ops.import_scene.fbx(filepath=src, use_anim=True, automatic_bone_orientation=False)

if not bpy.data.actions:
    raise SystemExit("no animation in " + src)

props = bpy.ops.export_scene.gltf.get_rna_type().properties
options = {"export_format": "GLB", "export_animations": True, "export_yup": True, "export_apply": False}
# each action becomes a glTF animation (the mode exists since Blender 3.6); one sample per frame avoids Bezier curves
if "export_animation_mode" in props:
    options["export_animation_mode"] = "ACTIONS"
if "export_force_sampling" in props:
    options["export_force_sampling"] = True
bpy.ops.export_scene.gltf(filepath=dst, **options)

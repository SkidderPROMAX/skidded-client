"""Lance par convert.py dans Blender, sans fenetre : FBX -> GLB (squelette et animations, sans maillage superflu).

    blender -b --factory-startup --python blender_fbx_to_glb.py -- entree.fbx sortie.glb

Ce fichier ne sert qu'a Blender (module bpy) ; convert.py le lit en texte et ne l'importe jamais.
"""
import sys

import bpy

args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
if len(args) != 2:
    raise SystemExit("usage : blender -b --python blender_fbx_to_glb.py -- entree.fbx sortie.glb")
src, dst = args

bpy.ops.wm.read_factory_settings(use_empty=True)
# Blender 4.2+ lit le FBX avec son importeur natif (wm.fbx_import) ; l'ancien greffon (import_scene.fbx) sert de repli.
if hasattr(bpy.ops.wm, "fbx_import"):
    bpy.ops.wm.fbx_import(filepath=src, use_anim=True)
else:
    bpy.ops.import_scene.fbx(filepath=src, use_anim=True, automatic_bone_orientation=False)

if not bpy.data.actions:
    raise SystemExit("aucune animation dans " + src)

props = bpy.ops.export_scene.gltf.get_rna_type().properties
options = {"export_format": "GLB", "export_animations": True, "export_yup": True, "export_apply": False}
# chaque action devient une animation glTF (le mode existe depuis Blender 3.6) ; un echantillon par image evite les courbes de Bezier
if "export_animation_mode" in props:
    options["export_animation_mode"] = "ACTIONS"
if "export_force_sampling" in props:
    options["export_force_sampling"] = True
bpy.ops.export_scene.gltf(filepath=dst, **options)

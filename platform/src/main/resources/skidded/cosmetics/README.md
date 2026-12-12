# Cosmetics module: client-side rendering only, no packet, no server mod (code: skidded.core.cosmetics, module: skidded.core.module.cosmetics)
config/    config.json (defaults + sober and max presets) and config.schema.json: generated from Schema (158 settings), do not edit them by hand in the repository
model/     rig.json: frozen 24-bone rig (32 px, head 10 px / body 22 px, shoulders 1.35 x the head); skidded-geo/1 JSON geometry from Lot 1
textures/  skin drawings (vanilla UV layout, 4096 px at most): Lot 1; anims/: <name>.anim.json skidded-anim/1, 30 fps, Lot 3
vfx/       particles, auras, orbiters: Lots 5 and 6; skybox/: skies: Lot 7 (an empty folder does not exist yet: nothing is invented)
In game    key F9 (toggle_key, F1-F12 or INSERT) toggles the module; .cosmetics reload | .cosmetics preset <nom>; file used: <config folder>/skidded/cosmetics/config.json
Hot reload: the file is reread every reload_poll_ticks (20); an invalid file is rejected entirely and the old one stays active, with a message "chemin = valeur : attendu ..."
Presets    active_preset selects a preset (a preset only changes what it names, base = defaults); keys, reload and safety are global, outside presets
Safety     each render hook goes through SafeRender (isolated begin/end section of the render bridge); after safety/max_errors (3) exceptions rendering shuts off until the next reload
Conversion python -I tools/cosmetics/convert.py emote.fbx -o output (FBX via Blender, GLB/glTF direct): retarget onto rig.json, 30 fps, <name>.anim.json; --list, --validate, --clip
Retarget   retarget_map.json maps the bones of a skeleton (Mixamo, Rigify, CC, Bip01) to those of the rig; no horizontal drift (a cosmetic never moves the player)
Checks     python -I tools/cosmetics/test_convert.py (converter); skidded.core.CoreCheck in the matrix: schema, validation, geometry, 90 deg rotations, cache, real module
Frozen rig: a rig change is decided, then RIG_SHA256 is updated in CosmeticsCheck; every converted animation and every cosmetic relies on its names and parents
Assumption: the targeted version was not specified: platform/ matrix (1.21.11 reference, 1.20.4, 1.16.5, 1.16.1, 1.8.9), Java 8 core with no Minecraft import, bridges per version
Licenses   no third-party asset is shipped in this folder; each model or animation added later declares its source and license before being shipped (CC-BY: attribution kept)

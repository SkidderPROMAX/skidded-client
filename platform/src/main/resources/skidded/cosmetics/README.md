# Module Cosmetics : rendu client seulement, aucun paquet, aucun mod serveur (code : skidded.core.cosmetics, module : skidded.core.module.cosmetics)
config/    config.json (defauts + presets sober et max) et config.schema.json : generes depuis Schema (158 reglages), ne pas les editer a la main dans le depot
model/     rig.json : rig fige de 24 os (32 px, tete 10 px / corps 22 px, epaules 1,35 x la tete) ; geometrie JSON skidded-geo/1 des le Lot 1
textures/  dessins de peau (disposition des UV vanille, 4096 px au plus) : Lot 1 ; anims/ : <nom>.anim.json skidded-anim/1, 30 i/s, Lot 3
vfx/       particules, auras, orbiteurs : Lots 5 et 6 ; skybox/ : ciels : Lot 7 (un dossier vide n'existe pas encore : rien n'est invente)
Au jeu     touche F9 (toggle_key, F1-F12 ou INSERT) bascule le module ; .cosmetics reload | .cosmetics preset <nom> ; fichier utilise : <dossier config>/skidded/cosmetics/config.json
Rechargement a chaud : le fichier est relu toutes les reload_poll_ticks (20) ; un fichier invalide est refuse en entier et l'ancien reste actif, avec un message "chemin = valeur : attendu ..."
Presets    active_preset choisit un preset (un preset ne modifie que ce qu'il nomme, base = defauts) ; les touches, le rechargement et la securite sont globaux, hors preset
Securite   chaque crochet de rendu passe par SafeRender (section isolee begin/end du pont de rendu) ; apres safety/max_errors (3) exceptions le rendu se coupe jusqu'au rechargement suivant
Conversion python -I tools/cosmetics/convert.py emote.fbx -o sortie (FBX via Blender, GLB/glTF direct) : retarget sur rig.json, 30 i/s, <nom>.anim.json ; --list, --validate, --clip
Retarget   retarget_map.json fait correspondre les os d'un squelette (Mixamo, Rigify, CC, Bip01) a ceux du rig ; pas de derive horizontale (un cosmetique ne deplace jamais le joueur)
Controles  python -I tools/cosmetics/test_convert.py (convertisseur) ; skidded.core.CoreCheck dans la matrice : schema, validation, geometrie, rotations 90 deg, cache, module reel
Rig gele   un changement de rig se decide puis met a jour RIG_SHA256 dans CosmeticsCheck ; toute animation convertie et tout cosmetique s'appuient sur ses noms et ses parents
Hypothese  la version visee n'etait pas precisee : matrice de platform/ (1.21.11 reference, 1.20.4, 1.16.5, 1.16.1, 1.8.9), coeur Java 8 sans import Minecraft, ponts par version
Licences   aucun asset tiers n'est livre dans ce dossier ; chaque modele ou animation ajoute plus tard declare sa source et sa licence avant d'etre livre (CC-BY : attribution conservee)

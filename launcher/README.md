# Launcher

Launcher Python/tkinter, comptes offline, Fabric + client. `Lancer.bat` installe `minecraft-launcher-lib` puis lance `launcher.py` (Python 3, commande `py`).

Le jar du client n'est pas dans le dépôt : copier `build/libs/skidded-client-<mcVersion>-<version>.jar` vers `launcher/mods/skidded-client.jar` (dossier ignoré par git). Pour l'instant le launcher n'attend qu'un jar, celui de `CLIENT_MC` ; la résolution version → jar viendra avec P5. Avec « Fabric + Skidded Client » coché, il refuse de démarrer sans ce jar ou pour une autre version (jamais de Fabric nu) ; décocher la case pour du vanilla. Il refuse aussi un Fabric Loader sous 0.20.1.

Les fichiers ont été importés tels quels depuis l'ancien dossier `Skidded Launcher` (SHA-256 identiques) : le commit d'import ne change aucun comportement.

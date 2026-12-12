# Matrice de versions (P3)

La matrice vit dans `platform/`, un build Gradle indépendant du build racine (client Meteor, 26.2). Le build racine, `scripts/gate.ps1` et `scripts/smoke.ps1` ne le voient pas : 26.2 est admis avant P3 et reste hors de l'axe de la matrice (sa liste de 1 393 classes devient une cellule du gate en P3d).

```
.\gradlew.bat -p platform build                      # les cinq versions : compilation, jar remappé, verifyPins
.\gradlew.bat -p platform :1.8.9:verifyPins          # une version
.\gradlew.bat -p platform :1.8.9:coreCheck           # le coeur Java 8 strict, exécuté sous le JDK du jeu
.\scripts\smoke-matrix.ps1 -Version 1.8.9            # le jeu démarre jusqu'à l'écran titre, dessine la sonde de rendu, lit l'écran, puis s'arrête (bureau Windows dédié)
.\scripts\gate-matrix.ps1                           # le gate de matrice : toutes les cellules, 26.2 comprise (4 minutes)
.\scripts\gate-matrix.ps1 -Versions 1.8.9 -Only build,classes   # un sous-ensemble de cellules
```

## Matrice (fermée)

| Version | Famille | Plugin | Mappings | Java du jeu | `--release` | Moteur de rendu | Smoke (menu, hôte, rendu, mixins, modules) |
|---|---|---|---|---|---|---|---|
| 1.21.11 | moderne, référence | Loom 1.17.21 | Mojang | 21 | 21 | `GuiGraphics` | vert, 19 s |
| 1.20.4 | moderne, compat | Loom 1.17.21 | Mojang | 17 | 17 | `GuiGraphics` | vert, 20 s |
| 1.16.5 | intermédiaire | Loom 1.17.21 | Mojang | 8 | 8 | `PoseStack` | vert, 19 s |
| 1.16.1 | intermédiaire (méta RSG) | Loom 1.17.21 | Mojang | 8 | 8 | `PoseStack` | vert, 18 s |
| 1.8.9 | legacy | Loom 1.17.21 + Ploceus 1.17.9 (Ornithe) | Feather gen2 `1.8.9+build.2` | 8 | 8 | fonction fixe | vert, 16 s |

Le Java du jeu et le `--release` viennent de la version Minecraft (`requiredJava` dans chaque `build.*.gradle.kts`), jamais d'une constante. Le code est compilé par un JDK 21 (`--release` n'existe pas avant JDK 9) et le jeu est lancé par un JDK du niveau exigé, fourni par le résolveur foojay.

**Règle d'admission.** Une version n'entre dans la matrice qu'avec : loader épinglé, hash des jars de sa chaîne d'outils vérifié par `verifyPins`, build vert, smoke vert (menu, hôte de paquets, sonde de rendu, cibles de mixins, gestionnaire de modules). Aucune version à moitié ajoutée ne reste dans l'arbre. La « cellule de gate » d'une version est l'ensemble de ses cellules dans `scripts/gate-matrix.ps1` (voir « Gate de matrice ») ; sa cellule `admission` est rouge pour un dossier, une déclaration, un pin ou une baseline qui n'a pas ses semblables.

## Ajouter une version

1. `version("<mc>").buildscript(...)` dans `platform/settings.gradle.kts`, une table `["<mc>"]` dans `platform/stonecutter.properties.toml`.
2. Trois mixins dédiés dans `platform/versions/<mc>/src/main/java/skidded/platform/mixin/` : `TitleScreenMixin` (menu atteint, dessin de la sonde), `DisplayMixin` (fin d'image) et `TickMixin` (`Minecraft.tick`, fin du tick). Un hôte aussi : `host/ClientHost.java` (noms Feather, fichier propre à 1.8.9) ou la branche de `platform/src/main/java/skidded/platform/host/ClientHost.java` qui couvre la version (noms Mojang, seuils `//? if`) ; voir `docs/p3-modules.md`. Un mixin ne se partage jamais entre familles. Une version qui n'a aucun des trois moteurs de rendu a besoin du sien (voir « Rendu »). Pour un jeu de mappings inconnu, lire le nom de classe avec `javap` dans le jar remappé de `platform/.gradle/loom-cache` (le chemin dépasse 260 caractères sous OneDrive : un outil sans préfixe `\\?\` ne l'ouvre pas, Java si).
3. `platform/versions/<mc>/pins.sha256` : un SHA-256 par coordonnée listée dans `extra["pins"]`, recoupé avec le `.sha256` publié à côté du jar sur le Maven d'origine.
4. `.\gradlew.bat -p platform :<mc>:build`, puis `.\scripts\smoke-matrix.ps1 -Version <mc>`.
5. Le major de bytecode attendu dans `$bytecode` de `scripts/gate-matrix.ps1` (52 pour Java 8, 61 pour 17, 65 pour 21), puis `.\scripts\gate-matrix.ps1 -Versions <mc> -Only classes,smoke,modules -Accept` pour écrire `docs/p3-gate/classes-<mc>.txt` et `docs/p3-gate/modules-<mc>.txt` (à relire : la ligne `modules` dit les capacités de l'hôte et les modules activés ou refusés) et `-Only admission` pour vérifier que la version est complète.

## Coeur Java 8 strict (`skidded.core`, P3b)

Le coeur est `platform/src/main/java/skidded/core/**` : le même texte pour les cinq versions, sans type Minecraft, Fabric ni Mixin. Les contrôles sont dans `platform/src/coreCheck/java/skidded/core/CoreCheck.java`, qui n'est pas livré dans le jar.

| Paquet | Contenu | Contrat |
|---|---|---|
| `skidded.core` | `Identifier` | `espace:chemin` immuable, mêmes jeux de caractères que Minecraft, sans registre (valable sous 1.8.9) |
| `math` | `Vec3`, `BlockPos`, `Rotation`, `MathUtil` | valeurs immuables ; convention d'angles de Minecraft (yaw 0 vers +z, pitch -90 vers le haut) ; `floor` par le bas, `wrapDegrees` dans [-180, 180) |
| `text` | `Text`, `Style`, `LegacyColor` | morceaux stylés sans héritage ; `toLegacy()` donne les codes `§` de 1.8.9 (couleur la plus proche parmi les 16), `parseLegacy()` les relit |
| `event` | `EventBus`, `CancellableEvent` | abonnement par classe exacte, priorités puis ordre d'abonnement, exception d'écouteur isolée, aucune réflexion à l'émission |
| `schedule` | `Scheduler` | ticks pilotés par l'hôte ; `runLater` utilisable depuis n'importe quel fil : c'est la passerelle du fil réseau vers le fil principal |
| `config` | `Setting`, `Config` | réglages typés et bornés ; fichier trié, écriture atomique ; une clé qu'aucun réglage ne déclare (module d'une autre version) est gardée et réécrite |
| `net` | `PacketPort`, `PlayerAction`, `PacketEvent` | envoi de chat et d'actions (sprint, accroupissement) ; l'événement de paquet n'a pas encore de producteur |
| `render` | `Renderer2D`, `PixelGrid`, `RenderProbe` | l'interface de dessin 2D (rectangle, texte, taille de l'écran GUI) que chaque moteur implémente, la lecture de pixels, et la sonde qui vérifie les deux ; voir « Rendu » |

**Contrôles, par version.**
- `verifyCore` compile le coeur seul : aucun classpath, `--release 8`, `-Xlint:all,-options -Werror`. Il refuse aussi toute directive Stonecutter dans le coeur : ce qui est vérifié est ce qui est livré partout. Il est accroché à `compileJava`. Essais négatifs, tous rouges : import `net.minecraft`, `var`, `List.of` (API Java 9), directive `//?`, cast redondant.
- `coreCheck` exécute `CoreCheck` sous le JDK du jeu (8 pour 1.8.9, 1.16.1, 1.16.5 ; 17 pour 1.20.4 ; 21 pour 1.21.11), compilé au `--release` de la version, avec pour seul classpath les classes du mod : un coeur qui aurait besoin de Minecraft échouerait en `NoClassDefFoundError`. Accroché à `check`, donc à `build`. Une condition fausse donne une sortie 1.
- Mesure : **227 contrôles ok** sous java 8, 8, 8, 17, 21 ; `gradlew -p platform build` en 5 à 10 s une fois les caches chauds.

**Hôtes de paquets.** `skidded.platform.host.ClientPacketPort` existe sous le même nom dans chaque version. Les noms viennent d'un `javap` sur le jar remappé de chaque version.
- 1.8.9 (Feather), fichier dédié : `ClientPlayNetworkHandler.sendPacket` (NetHandlerPlayClient) envoie `PlayerMovementActionC2SPacket(Entity, Action)` (C0BPacketEntityAction) ; chat par `LocalClientPlayerEntity.sendChat`.
- 1.16.1, 1.16.5, 1.20.4, 1.21.11 (noms Mojang), un seul fichier partagé avec deux écarts en directives (moins de 20 lignes) : le chat (`LocalPlayer.chat` avant 1.19.1, `connection.sendChat` et `sendCommand` après) et l'accroupissement (`PRESS_SHIFT_KEY` avant 1.21.2 ; à partir de 1.21.2 l'enum `Action` n'a plus ces constantes et l'accroupissement passe par `ServerboundPlayerInputPacket(Input)`).
- Au menu, le smoke charge l'hôte et imprime `[skidded-smoke] packet-port connected=false`. Prouvé : l'hôte se charge et les noms remappés de `isConnected()` se résolvent. Non prouvé : `sendChat` et `sendAction` ne sont vérifiés que par compilation et remap, pas dans une partie.

## Rendu (P3c) : trois moteurs, une interface

Le coeur ne dessine pas : il parle à `skidded.core.render.Renderer2D` (`fillRect`, `drawText`, `textWidth`, `fontHeight`, `guiWidth`, `guiHeight`, `guiScale` ; pixels GUI, couleurs ARGB). Chaque famille a son moteur, aucun ne cherche à cacher l'autre : ils n'ont en commun que cette interface.

| Moteur | Versions | Fichier | Appels du jeu |
|---|---|---|---|
| fonction fixe | 1.8.9 | `versions/1.8.9/.../render/LegacyRenderer2D.java` (dédié) | `GuiElement.fill`, `TextRenderer.draw`, `Window` (échelle) |
| `PoseStack` | 1.16.1, 1.16.5 | `src/main/.../render/PoseStackRenderer2D.java` (partagé, garde `>=1.16 <1.20`) | `GuiComponent.fill(PoseStack, ...)`, `Font.draw(PoseStack, ...)` |
| `GuiGraphics` | 1.20.4, 1.21.11 | `src/main/.../render/GuiGraphicsRenderer2D.java` (partagé, garde `>=1.20`) | `GuiGraphics.fill`, `GuiGraphics.drawString` |

Le moteur est construit dans le crochet `TitleScreen.render` (fin de méthode) de chaque version, avec l'objet de rendu que le jeu y passe (`PoseStack` ou `GuiGraphics` ; 1.8.9 n'en a pas). Les deux fichiers partagés sont écrits pour l'état de la version active (1.16.5) : `PoseStackRenderer2D` y est actif, `GuiGraphicsRenderer2D` y est commenté par Stonecutter.

**Sonde.** `RenderProbe` dessine un rectangle magenta de 24 sur 16 en (4, 4), puis en (4, 24) un cadre noir opaque portant le texte blanc « Skidded 0123 », sans ombre. Elle vérifie les pixels réellement affichés : lus par `glReadPixels` (`FramebufferReader`, commun à LWJGL 2 et 3) sur `GL_BACK`, en tête de `Minecraft.updateDisplay` (1.8.9) ou de `Window.updateDisplay` (les autres, `DisplayMixin`), donc image complète et tampons pas encore échangés. Le rectangle doit être exact, le texte ne contenir que du blanc et du noir. Ligne imprimée : `render rect=ok text-pixels=N text-other=M text-hash=H ok`, où `H` est l'empreinte FNV-1a 64 bits du masque du texte.

**Mesure, cinq versions, bureau dédié : la même ligne.**

```
render rect=ok text-pixels=628 text-other=0 text-hash=a89a9ea4296f09b ok
```

`scripts/smoke-matrix.ps1` exige cette ligne (sinon rouge) et l'écrit dans `platform/build/smoke/<version>/render.txt`. La comparaison entre versions est faite par le gate de matrice (P3d). Sous 1.21.11, le GUI est différé (le `GuiGraphics` accumule des commandes dessinées en fin d'image) : la lecture en tête de `Window.updateDisplay(TracyFrameCapture)` voit pourtant le résultat.

**Limites.** La sonde attend 120 images après le menu avant de dessiner (`SETTLE_FRAMES`) : le fondu du logo de chargement et celui des widgets du titre recouvriraient le dessin. 120 est suffisant dans les mesures, pas démontré ; au bout de 600 images (`FRAME_LIMIT`) sans dessin, la ligne est `render timeout` et le smoke est rouge. La sonde prouve rectangle et texte sans anticrénelage à l'échelle GUI de la fenêtre du smoke (non imprimée ; le même nombre de pixels sur les cinq versions l'implique identique) ; ni les dégradés, ni la transparence, ni d'autres échelles GUI ne sont couverts.

## Gate de matrice (P3d)

`scripts/gate-matrix.ps1` : une cellule par (version, contrôle). Une cellule rouge fait sortir en 1 : la phase n'est pas sortie. À lancer avant chaque commit qui touche `platform/`, `scripts/` ou `docs/p3-*`. Quatre minutes en tout : 104 s pour les cinq versions, 125 s pour la colonne 26.2.

| Cellule | Portée | Contrôle |
|---|---|---|
| `admission` | matrice | `settings.gradle.kts`, `platform/versions/*`, l'oracle de bytecode du script, `pins.sha256` et la baseline de classes désignent exactement les mêmes versions (aucune version à moitié ajoutée) |
| `plugins` | matrice | SHA-256 des jars Stonecutter, Loom, Ploceus et foojay du cache Gradle = `platform/plugins.sha256` ; toute copie en cache doit être le pin |
| `refresh` | matrice | `Refresh active project` ne change aucun des 138 sources ; la version active de Stonecutter est `vcsVersion` |
| `pins` | version | `verifyPins --rerun` |
| `core` | version | `verifyCore --rerun`, puis `coreCheck --rerun` sous le JDK du jeu (1 210 contrôles) |
| `build` | version | `:<v>:build` |
| `classes` | version | la liste des classes du jar est `docs/p3-gate/classes-<v>.txt` (124 classes par version, seuls le moteur de rendu, l'hôte et les mixins diffèrent) ; le major de chaque classe, lu dans le jar, est 52 (1.8.9, 1.16.1, 1.16.5), 61 (1.20.4) ou 65 (1.21.11) |
| `smoke` | version | `smoke-matrix.ps1` : sortie 0, menu, hôte de paquets, sonde de rendu, `mixins … ok` (toutes les cibles de la config de mixins se chargent : chacune est forcée par `Class.forName`, car un mixin ne s'applique ou ne rate qu'au chargement de sa cible), `chat-in received=1 ok` (un message de chat poussé au menu arrive une fois, et une seule, aux modules : le crochet du chat entrant est appliqué et lit le bon texte), `host input=ok idle=ok` (l'hôte tient une touche et la relâche : `isDown` le relit, sur les options du jeu ; hors partie, `player()`, `entities()`, `block()`, `crosshair*()`, `latencyMillis()` et `container()` répondent « rien » au lieu de lever, car un module actif dès le menu ne doit pas planter le jeu), `modules … errors=0 ticked=yes ok` (le gestionnaire active ce que la plage et l'hôte permettent, refuse le reste, recalcule la règle indépendamment, et le jeu tique au moins 5 fois pendant l'essai) |
| `render` | matrice | les lignes de rendu des cinq versions sont identiques et égales à `docs/p3-gate/render.txt` |
| `modules` | version | les quatre lignes `mixins`, `chat-in`, `host` et `modules` du smoke sont égales à `docs/p3-gate/modules-<v>.txt` : mêmes cibles de mixins, mêmes capacités d'hôte, mêmes modules activés et refusés (avec la raison, plage ou capacité) |
| `root` | 26.2 | `scripts/gate.ps1` rejoué tel quel : ses quatre étapes sont les cellules `build`, `smoke` (nu, Sodium, Sodium+Vfp), `fingerprint` (sources racine contre 1.21.11 : 1 071 erreurs, 217 empreintes) et `classes` (1 393) de la colonne 26.2 |

**Baselines.** `-Accept` réécrit `classes-<v>.txt`, `render.txt` et `modules-<v>.txt` ; le delta se justifie dans le message du commit. Il ne rattrape jamais un mauvais niveau de bytecode. Les invariants « exactement −144 » du gate de P2 ne passent pas la version 1.21.11 : chaque version a sa liste, et 26.2 garde la sienne (1 393) par la cellule `root`.

**Le gate refuse (essais négatifs, chacun restauré ensuite).** Un pin altéré (`verifyPins` en échec) ; un hash de plugin altéré ; une baseline de classes tronquée ; un major attendu changé (48 classes hors major) ; `--release 21` forcé sous 1.8.9 (`coreCheck` lève `UnsupportedClassVersionError` sous JDK 8 : build rouge ; c'est la cellule `core` qui le voit en premier, le major lu dans le jar est la seconde barrière, et la seule qui voit un `--release` trop bas) ; Stonecutter laissé dans l'état 1.20.4 avec le marqueur à 1.16.5 (le refresh modifie 3 sources) ; un bloc `//? if` sans fermeture (Stonecutter refuse) ; une version qui rend 627 pixels au lieu de 628 ; une baseline de rendu différente ; un `render.txt` absent ; un dossier `platform/versions/1.12.2` sans pin ni baseline ; la baseline de classes de 26.2 tronquée (cellule 26.2 rouge, sortie 1) ; une baseline `modules` altérée (`ticked=no`) ou absente (la cellule `modules` et la cellule `admission` rougissent) ; un mixin dont la méthode cible n'existe pas, sous 1.16.5 (la classe est chargée dès le menu : le jeu plante, smoke rouge) et sous 1.21.11 (`ClientPacketListener` n'est pas chargée au menu : seul l'audit la voit, `failed=[…ClientPacketListener:RuntimeException] KO`) ; le crochet du chat entrant neutralisé (`chat-in received=0 KO`). Côté `coreCheck`, trois mutations du code des modules sont vues : l'ordre des deux tirages de position de `BastionLocator` échangé, le type de bastion inversé, la gravité de `PearlPhase` à 0,04 au lieu de 0,03 ; et, pour les modules de combat, six autres : une cible animale acceptée par `Targets.hostile`, la phase fractionnaire d'`AutoClicker` perdue (160 clics au lieu de 180 à 220 sur 400 ticks), l'eau qui n'arrête plus `CritAura`, `HitSelect` qui annule à `hurtTime >= maxhurt` au lieu de `>`, `Reach` sans front montant (attaque à l'activation, bouton enfoncé), le facteur de `LagCompensation` ignoré (13 au lieu de 12) ; et, pour les modules de ferme, dix autres : une culture récoltée un âge trop tôt, un semis posé sans vide au-dessus, les rangs de la pierre et du fer échangés, le seuil de faim exclusif, le vol du flotteur pris pour une touche, la pause par animal supprimée, la pile à déplacer jamais ramassée par `ChestOrganizer`, sa garde contre une pile déjà bien placée retirée (6 clics au lieu de 3), le plafond de clics de `ShulkerUnload` retiré (150 clics au lieu de 54), la vie au seuil non arrêtée de `XpFarmLoop` (chacune restaurée ensuite ; une onzième, `!first || second` remplacé par `second`, est équivalente (les deux cases ne sont jamais vides ensemble) et n'est pas comptée).

**Ce que le gate ne voit pas.** Aucune partie n'est rejointe : `sendChat` et `sendAction` ne sont vérifiés que par compilation ; la sonde de rendu ne couvre qu'une échelle GUI ; les jars de plugins sont contrôlés dans le cache, pas au téléchargement (un build lancé hors du gate exécute déjà le jar qu'il trouve) ; la distribution Gradle du wrapper n'a pas de hash dans `gradle-wrapper.properties`.

**Smoke sans écran.** Le bureau Windows dédié de `smoke-matrix.ps1` est l'équivalent de xvfb : aucune fenêtre chez l'utilisateur, aucune dépendance au focus. xvfb lui-même n'est pas essayé : cette machine n'a pas de Linux (`wsl.exe` : sous-système non installé), et `smoke-matrix.ps1` est propre à Windows. Sur un CI Linux, le même `runClient -Pskidded.smoke` sous `xvfb-run` reste à écrire et à mesurer.

## Faits d'outillage mesurés

- **`remapJar` peut échouer une fois sur cinq versions en parallèle.** `Failed to remap … java.lang.RuntimeException: Failed to create service instance` sous `:1.16.1:remapJar` (P3e, un cas sur une trentaine de builds) ; la même tâche relancée seule passe. La cellule `build` du gate est alors rouge et le détail pointe `platform\build\gate\gradle.log` : relancer le gate suffit. Cause non analysée.
- **Gate de matrice : `--continue` et `--rerun`.** Un seul appel Gradle pour toutes les versions (`--continue --console=plain`, tâches `:<v>:verifyPins --rerun`, etc.) ; l'état de chaque tâche vient de la ligne `> Task :<v>:<tâche>` (sans suffixe = exécutée, `FAILED`, `UP-TO-DATE`, absente = non exécutée, donc rouge). `scripts/gate.ps1` est rejoué dans le même processus avec `6>&1` : par `powershell -File`, une liste `a,b` arrive en une seule chaîne, et le détail rouge d'une étape tient sur plusieurs lignes dans un seul message (regex `(?s)`).

- **Stonecutter, directives.** Les conditions imbriquées fonctionnent (le bloc `/* */` intérieur d'un bloc inactif est réécrit en `/^ ^/`). Une condition peut envelopper un fichier entier : c'est ainsi que `ClientPacketPort` partagé est inactif sous 1.8.9. Pas de Javadoc (`/** */`) dans un bloc conditionnel. La version active (`vcsVersion`, 1.16.5) se compile en place : le texte partagé doit rester dans son état, ce que vérifie `Refresh active project` (rien ne doit changer dans `git status`). Les autres versions se compilent depuis `versions/<v>/build/generated/stonecutter/`. Lancer cette tâche depuis PowerShell : depuis Git Bash, son nom avec espaces donne une erreur de guillemets de `cmd`.

- **Stonecutter 0.10 exige une JVM 25 pour exécuter Gradle** (« Dependency requires at least JVM runtime version 25 »). `platform/gradle/gradle-daemon-jvm.properties` fixe `toolchainVersion=25` ; le build racine reste sur la JVM 21.
- **Ornithe n'est pas un autre loader.** Pour 1.8.9, le build utilise Loom 1.17.21 (le même pin que la racine), le plugin Ploceus 1.17.9 (la ligne de release alignée sur Loom 1.17 ; la ligne 1.18 exige un Loom 1.18), `setIntermediaryGeneration(2)` et les mappings `feather-gen2`. Le loader est Fabric Loader 0.20.1, dont les classes sont en bytecode Java 8. « Pas de Fabric sous 1.8.9 » ne vaut que pour Fabric API.
- **Mixin vaut 0.8.7 partout**, livré par le loader (`sponge-mixin 0.17.5+mixin.0.8.7`), 1.8.9 compris ; le brief annonçait 0.8.5. MixinExtras 0.5.5 est chargé aussi.
- 1.8.9 tourne sous LWJGL `2.9.4+legacyfabric`. Sous Windows, le smoke ouvre une vraie fenêtre GL, sur un bureau dédié (voir plus bas) ; xvfb relève de P3d.
- **Le smoke tourne sur un bureau Windows dédié** (`CreateDesktop`, process dans un objet Job, tués ensemble). Mesuré sur 1.20.4 et 1.21.11 lancés sur le bureau courant, fenêtre derrière une autre application : le menu n'arrive qu'après un clic sur la fenêtre du jeu (3 min 39 s et 6 min 14 s d'attente). Le fil de rendu tourne (`glfwWaitEventsTimeout`), tous les autres fils sont inactifs, et aucun code Minecraft de ce chemin ne lit le focus. Sans effet : lever la bride d'énergie du process, poster des `WM_MOUSEMOVE` ; Windows refuse `SetForegroundWindow` et `SwitchToThisWindow` quand une autre application a le premier plan. La cause exacte n'est pas établie ; le contournement est mesuré (1.20.4 : 17 s sur le bureau dédié). 1.8.9, 1.16.1 et 1.16.5 ne la voient pas : leur écran titre est créé avant le premier rechargement des ressources, celui de 1.20.4 et 1.21.11 après.
- **Arrêt du jeu : `Minecraft.getInstance().stop()`, pas `Runtime.halt`.** Avec `halt(0)`, 1.20.4 et 1.21.11 (LWJGL 3) sortent en `0xC0000409` (arrêt d'urgence natif) alors que le menu est atteint. `stop()` existe sous le même nom dans les cinq versions (Feather : `stop()` pose `running=false`, la boucle appelle ensuite `shutdown()`). La cause du `0xC0000409` n'est pas analysée.
- **Le Maven Ornithe ne publie ni `raven`, ni `sparrow`, ni `nests` pour 1.8.9** (`maven-metadata.xml` : aucune version 1.8.9). Ils ne sont pas déclarés. OSL n'est pas déclaré non plus : le smoke n'en a pas besoin ; à ajouter avec le premier module qui en dépend.
- **Classe du menu sous Feather : `net.minecraft.client.gui.screen.menu.TitleScreen#init`** (et non `gui.screen.TitleScreen`).
- **`downloadAssets` tourne sur 1 thread pour 1.8.9** : l'index d'assets 1.8 contient des hashs en double, et Loom 1.17.21 supprime deux fois le même `.lock` en parallèle (`NoSuchFileException`, reproduit deux fois). Les autres versions n'en ont pas besoin.
- Le « Realms module missing » du journal 1.8.9 est le comportement normal de `RealmsRemover` (Ploceus), pas un crash.

## Pins

### Jars de chaîne d'outils, vérifiés par `verifyPins`

Chaque valeur est aussi celle du fichier `.sha256` publié à côté du jar. Le détail est dans `platform/versions/<mc>/pins.sha256`.

| Coordonnée | SHA-256 |
|---|---|
| `net.fabricmc:fabric-loader:0.20.1` | `d0c5a082e07410aaff9de7ab196aa6b4236002870f9ba3ad5c1260fcce5110ad` |
| `net.fabricmc:intermediary:1.16.1:v2` | `1daffb2da1503d79ab3f9ea3cf258ec5045cc41204d2a1151321e26652f3c654` |
| `net.fabricmc:intermediary:1.16.5:v2` | `d2e35bbd6aa35c2fe0880e064ea428cb7e2355010903ebad67e4048348bc25a0` |
| `net.fabricmc:intermediary:1.20.4:v2` | `c2df2c16cfdbf291a748aa937c80e79dc74cf7a3ef6266891d370a0e1f03cc4f` |
| `net.fabricmc:intermediary:1.21.11:v2` | `f45b9530d0becae596fd48743e3ee1733cc2cdc69128cdb7d8d3571de163ab87` |
| `net.ornithemc:feather-gen2:1.8.9+build.2:v2` | `e64635f25a8bed6633690528ebe346a01ceb7c40a38d6d782a36726150e2e030` |
| `net.ornithemc:calamus-intermediary-gen2:1.8.9:v2` | `45552a6227c40bbd172c2b33c2130365c0c155baaef906a19e4ad313fdc88a25` |

`verifyPins` échoue sur un hash différent et sur une liste de coordonnées qui n'est pas celle du fichier (essayé : hash faux, ligne absente ; un BOM est toléré). Il détecte un jar republié ou altéré. Il ne protège pas d'une purge du Maven : un build à froid échoue alors.

### Plugins de build, vérifiés par le gate

Ces jars sont résolus par `pluginManagement` et ne passent pas par `verifyPins`. Leurs hashs sont ici et dans `platform/plugins.sha256` ; la cellule `plugins` du gate de matrice les compare à ceux du cache Gradle avant tout appel Gradle du gate. Le build lui-même ne les vérifie pas.

| Plugin | Source utilisée par le build | SHA-256 |
|---|---|---|
| Stonecutter `dev.kikugie:stonecutter:0.10` | portail Gradle (`plugins-artifacts.gradle.org`, chemin adressé par le hash, 7 495 231 octets) | `5f03f42ae3d519cdcd73268a75ee99b49105a540cfaa3c23bee3e4dae838fb3e` |
| Loom `net.fabricmc:fabric-loom:1.17.21` | Maven Fabric | `89c08938d865621172e3fb31036081399b2731a4971f599b42724b2509ff5b64` |
| Ploceus `net.ornithemc:ploceus:1.17.9` | Maven Ornithe | `04ece99cb468571d2f053fb6e3bffed56abc2661c33a0654358e6356a34cb863` |
| foojay `org.gradle.toolchains:foojay-resolver:1.0.0` | portail Gradle | `78b86a47dfdf7697c9bd15da78983fd80da7247d6e02fc106bdf07e0388b60a8` |

**Stonecutter 0.10 existe en deux jars différents.** Le Maven de Kikugie sert `f2c08076f7cade607ffd80ced18b174ce0ba99a06c8445df7302a117f6307ae6` (7 511 042 octets). Entre les deux : 115 classes ont un CRC différent, 13 n'existent que dans la copie du portail, 22 que dans celle du Maven de Kikugie (le packaging d'antlr-kotlin diffère). Une des deux a été republiée sous le même numéro de version. Le build prend la copie du portail, parce que `gradlePluginPortal()` précède le Maven de Kikugie dans `pluginManagement.repositories` et que le portail est immuable (chemin adressé par le hash). Changer l'ordre des dépôts changerait le jar sans changer la version : ne pas le faire sans mettre le pin à jour.

## Conditions ouvertes reportées

- Sodium reste bloqué à 0.9.1, la variante `sodium094` n'est pas faite, le rendu des fluides de Xray n'est pas rétabli. Rien de cela ne touche `platform/`.
- Baritone et Iris sont `compileOnly` dans `main` (racine) ; leur isolation par version est hors de P3a.
- Le gate racine compile avec `--release 21` et ne voit pas le niveau Java 17 (76 `case <Type> <nom>` dans 11 fichiers, `getFirst`/`getLast`/`reversed`). Dans `platform/`, chaque version compile avec son propre `--release`, donc ce trou n'y existe pas pour le code de `platform/`.
- Le gate racine reste celui de P2 (`scripts/gate.ps1`) ; le gate de matrice le rejoue dans sa colonne 26.2. Ni l'un ni l'autre n'est branché sur un CI : il n'y en a pas dans ce dépôt pour `platform/`.

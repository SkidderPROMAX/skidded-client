# Gate de P2

Décision, procédure et mesure de départ. Le script est `scripts/gate.ps1`.

## Décision

La règle « build vert sur 26.2 et sur 1.21.11 à chaque commit » est suspendue pour P2 : le sous-projet 1.21.11 n'existe pas avant P3, il n'y a rien à construire. Elle est remplacée, pour chaque commit de P2, par quatre conditions :

1. le build 26.2 est vert (`./gradlew build`, qui inclut `verifyPins`) ;
2. le smoke est vert (`scripts/smoke.ps1`, sans mod tiers) ;
3. l'empreinte des erreurs de compilation du code partagé contre 1.21.11 est au plus égale à la baseline ci-dessous, et ne contient aucune catégorie nouvelle : chaque couple (diagnostic, symbole) peut baisser mais pas monter. Un simple total pourrait cacher un échange, une erreur corrigée et une autre introduite ;
4. la liste des classes du jar 26.2 est inchangée.

Critère d'arrêt : un commit qui fait monter les erreurs 1.21.11 reçoit son correctif avant le domaine suivant.

Budget : si P2 dépasse environ 15 commits sans que P3 ait commencé, on s'arrête et P3 passe en premier.

Décompte (`git rev-list --count pre-p2..HEAD`) : 15 au commit qui remplace `_`, dont 9 avant la baseline (les corrections obligatoires, le harnais de smoke, le gate) et 6 de domaine (shim Sodium, pont VFP, trois commits du launcher, `_`). Le budget est atteint : P2 s'arrête là et le commit suivant relève de P3. Le remplacement de `_` est un seul commit transversal et non un par domaine, pour tenir ce budget ; sa répartition est dans son message. Restent hors de P2 : l'isolation de Baritone et d'Iris derrière une interface, et le niveau Java 17 du code partagé (voir les limites).

Sans changement : ne jamais casser 26.2 ni 1.21.11 pour faire passer une version plus ancienne.

## Lancer le gate

```
scripts/gate.ps1                      # les quatre étapes
scripts/gate.ps1 -Only fingerprint    # une étape (build, smoke, fingerprint, classes)
scripts/gate.ps1 -SmokeWith Sodium,Sodium+Vfp   # smoke nu, puis une fois par variante (mods tiers au runtime : Sodium, Vfp, Baritone, combinables avec +)
```

Code de sortie 0 si vert. Les étapes durent environ 10 s (build à chaud), 35 s à 2 min (smoke), 10 s (empreinte, une fois Loom en cache), moins d'1 s (classes). La première empreinte télécharge Minecraft 1.21.11 et ses mappings.

- **Empreinte.** `scripts/gate.ps1` recopie `src/main/java` dans une copie scratch (par défaut `build/gate/1.21.11`, option `-Work`), avec le catalogue de versions réécrit par `scripts/gate/1.21.11/overlay.properties` et `scripts/gate/1.21.11/build.gradle.kts` pour dépendances. Gradle (Loom, mode remap, mappings Mojang) ne fait que construire le classpath de compilation ; `javac` est ensuite lancé directement, avec `--release 21 -XDrawDiagnostics -XDshould-stop.ifError=FLOW -Xmaxerrs 1000000 -proc:none`. Une empreinte est la clé du diagnostic plus ses arguments, sans fichier, ligne ni emplacement : déplacer un fichier ne la change pas. Les diagnostics sans argument (par exemple `method.does.not.override.superclass`) sont comptés sans détail.
- **Classes.** Les entrées `.class` du jar sont comparées, nom pour nom, à `docs/p2-gate/classes-26.2.txt`. Un commit qui ajoute ou renomme des classes à dessein (le shim Sodium en ajoute) passe `-AcceptClasses` et écrit le delta dans son message.
- **Re-baseline.** `-WriteBaseline` réécrit `docs/p2-gate/fingerprint-1.21.11.txt`. À n'utiliser que si un commit révèle légitimement des erreurs jusque-là masquées (javac n'atteint pas tout d'un coup), avec la justification dans le message du commit. Une baisse ne se re-baseline pas : un commit qui corrige des erreurs réécrit le fichier dans le même commit.

## Mesure de départ

Mesurée sur `649da3af8` (code partagé identique au code 26.2), dans une copie scratch du gate (`gate-1.21.11\`, chemin local retiré).

| Élément | Valeur |
|---|---|
| Minecraft, mappings | 1.21.11, mappings Mojang officiels (Loom 1.17.21, `net.fabricmc.fabric-loom-remap`) |
| JDK | Temurin 21.0.13, cible `--release 21` |
| Fabric API | 0.141.7+1.21.11 (modules `fabric-api-base`, `fabric-resource-loader-v1`, `fabric-renderer-indigo`) |
| Sodium, Lithium, Iris | `mc1.21.11-0.8.15-fabric`, `mc1.21.11-0.21.4-fabric`, `1.10.8+1.21.11-fabric` |
| ModMenu | 17.0.1 (release ; la matrice annonçait « bêta seulement », la 17.0.0 et la 17.0.1 sont des releases) |
| Baritone | `1.21.11-20260103.131549-1`, SHA-256 `3e8c7ab86b7c0148f8711ca2e7cb608712dbc2a97253de0f131ec3db41a2bd3c` (identique au `.sha256` du Maven Meteor) |
| ViaFabricPlus | 4.4.15 |
| Seule adaptation d'un fichier source | en-tête de `meteor-client.classtweaker` : `official` devient `named` |

**1 235 erreurs, 226 empreintes distinctes, dans 322 des 980 fichiers.** Les 658 autres compilent sans erreur contre 1.21.11 dans cet état.

### Par catégorie

| Diagnostic | Erreurs | Empreintes | Sens |
|---|---|---|---|
| `cant.resolve.location` | 620 | 81 | classe ou variable introuvable |
| `cant.resolve.location.args` | 345 | 89 | méthode introuvable |
| `preview.feature.disabled.plural` | 144 | 1 | variable anonyme `_`, Java 22 ; en préversion en 21 |
| `doesnt.exist` | 58 | 17 | paquet absent |
| `cant.apply.symbol` | 22 | 14 | méthode présente, signature différente |
| `method.does.not.override.superclass` | 20 | 1 | `@Override` sans méthode parente |
| `cant.resolve` | 14 | 13 | symbole introuvable, sans emplacement |
| autres (`is.preview`, `cant.apply.symbols`, `prob.found.req`, `does.not.override.abstract`, `cant.deref`, `not.within.bounds`) | 12 | 10 | |

### Par domaine

| Domaine (`meteordevelopment/meteorclient/…`) | Erreurs | Fichiers en erreur / fichiers |
|---|---|---|
| `systems/modules` | 294 + 14 | 73 + 1 / 221 |
| `utils` | 253 | 49 / 128 |
| `mixin` | 253 | 63 / 212 |
| `renderer` | 144 | 14 / 22 |
| `gui` | 129 | 36 / 138 |
| `commands` | 41 | 33 / 57 |
| `settings` | 38 | 21 / 37 |
| `systems/hud` | 28 | 14 / 35 |
| `events` | 11 | 3 / 68 |
| `systems/accounts` | 8 | 3 / 12 |
| racine (`MeteorClient`, `MixinPlugin`) | 8 | 1 / 2 |
| `mixininterface` | 4 | 2 / 21 |
| `systems/proxies`, `systems/macros` | 2 + 2 | 2 + 1 / 3 + 2 |
| `pathing`, `modintegration`, `systems`, `systems/config`, `systems/friends`, `systems/waypoints` | 1 chacun | 1 chacun |

Les 14 erreurs en plus dans `systems/modules` sont dans un des deux `StashFinder.java` (`donut` ou `world`), indiscernables par le nom seul dans le diagnostic brut.

### Ce qui domine

| Erreurs | Symbole | Lecture |
|---|---|---|
| 144 | variable anonyme `_` | langage, pas API : remplacée par une variable nommée dans les 144 fichiers (voir l'historique) |
| 119 | `GuiGraphicsExtractor` | classe absente en 1.21.11, qui a `GuiGraphics` (vérifié sur le jar remappé) |
| 110 | `EntityTypes` (variable) | absent en 1.21.11, non examiné plus loin |
| 110 | `Gui.screen()` | méthode absente en 1.21.11, où l'écran courant est le champ `Minecraft.screen` (vérifié) |
| 32 | `BlockEntityTypes` (variable) | absent en 1.21.11, non examiné plus loin |
| 27 | `mainCamera` | absent en 1.21.11, non examiné plus loin |
| 22 | `levelExtractor` | absent en 1.21.11, non examiné plus loin |
| 20 | `@Override` sans parent | méthodes de mixins ou d'écrans dont la parente n'existe plus |
| 16 | paquet `net.minecraft.client.renderer.state.level` | absent en 1.21.11 |

Une part notable semble mécanique (variables anonymes, l'accès à l'écran courant, le renommage de `GuiGraphics`) et se règlerait par un petit nombre d'indirections plutôt que fichier par fichier. `renderer` et les mixins de rendu sont probablement le cœur réel de la divergence : à confirmer fichier par fichier au moment de l'extraction.

## Limites de la mesure

- C'est une mesure de **compilation**. Elle ne dit rien du comportement en 1.21.11 (mixins appliqués, rendu), que seul P3 pourra tester.
- javac peut ne pas atteindre toutes les erreurs d'un coup : certaines n'apparaissent qu'une fois d'autres corrigées. `should-stop.ifError=FLOW` pousse l'attribution aussi loin que possible, pas plus. D'où la règle de re-baseline.
- Les empreintes sans symbole (20 `@Override`) ne distinguent pas deux fichiers : un échange entre deux de ces erreurs passerait.
- Les pins 1.21.11 sont des candidats, mesurés mais non compilés par le build : Sodium 0.8.15 et les autres ne sont pas vérifiés par `verifyPins`.
- Le sous-ensemble Fabric API (3 modules) reprend celui du build 26.2 ; une API absente de ces modules serait signalée comme erreur, pas comme dépendance manquante.
- Le gate compile en `--release 21` : il ne voit pas ce que 1.20.1 (Java 17) refusera. Le code partagé garde 76 `case <Type> <nom>` (motifs de type dans un `switch`, Java 21) dans 11 fichiers, et 49 lignes qui appellent `getFirst`, `getLast`, `removeFirst`, `removeLast` ou `reversed` : une part est de l'API Java 21 (`SequencedCollection`), le reste porte sur des `Deque` ou `LinkedList`, qui les ont depuis longtemps. À trier avec le sous-projet 1.20.1.

## Contrôles du gate lui-même

Mesurés sur la même copie scratch :

| Essai | Résultat attendu | Résultat |
|---|---|---|
| fichier ajouté qui référence une classe inexistante | rouge, empreinte nouvelle | rouge : 1 238 erreurs contre 1 235, 3 empreintes nouvelles |
| `AirJump.java` (1 erreur) retiré : `Modules.java` ne trouve plus la classe | rouge même à total inchangé | rouge : 1 235 contre 1 235, mais `+1 cant.resolve.location AirJump` |
| `AirJump.java` déplacé dans un autre dossier, même paquet | vert | vert : 1 235, 226 empreintes |
| même arbre relancé sans `-WriteBaseline` | vert | vert, 0 empreinte en hausse |

Le deuxième essai est le cas qui compte pour P2 : sortir un fichier divergent du code partagé fait disparaître ses erreurs mais fait apparaître celles de tout ce qui le référence (ici l'enregistrement dans `Modules`). Une extraction ne passe le gate que si ces références passent aussi par une indirection.

## Liste des classes 26.2

`docs/p2-gate/classes-26.2.txt` : 1 393 classes dans `skidded-client-26.2-local.jar` (1 574 entrées, dont 13 jars imbriqués), établie sur `649da3af8`.

## Historique de la baseline

Chaque commit de P2 qui fait baisser les erreurs réécrit `fingerprint-1.21.11.txt` (`-WriteBaseline`) : la baisse devient le nouveau plafond.

| Après | Erreurs | Empreintes | Classes |
|---|---|---|---|
| mesure initiale (`649da3af8`) | 1 235 | 226 | 1 393 |
| shim Sodium : les 9 mixins sortent du code partagé | 1 221 | 223 | 1 393 (9 renommées) |
| pont VFP : `GeneralSettingsMixin` sort du code partagé | 1 215 | 218 | 1 393 (inchangée) |
| variable anonyme `_` remplacée dans 144 fichiers | 1 071 | 217 | 1 393 (inchangée) |

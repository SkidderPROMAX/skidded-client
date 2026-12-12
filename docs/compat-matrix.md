# Matrice de compatibilité

Seule la ligne 26.2 est construite et testée aujourd'hui. Les autres lignes sont les pins candidats relevés en P0c, pas encore compilés (P3 et suivants). Les `-SNAPSHOT` nus seront remplacés par un horodatage au moment du pin.

| MC | Tier | Fabric API | Sodium | Baritone | ViaFabricPlus | État |
|---|---|---|---|---|---|---|
| 26.2 | A | 0.161.1+26.2 | 0.9.1 (0.9.4 bloqué, voir plus bas) | `26.2-20260813.152229-1` | 5.0.3 | construit, smoke vert |
| 1.21.11 | A | 0.141.7+1.21.11 | 0.8.15 | `1.21.11-20260103.131549-1` | 4.4.15 | compilation mesurée (docs/p2-gate.md), pas construit |
| 1.21.4 | B | 0.119.4 | 0.6.13 | `1.21.4-SNAPSHOT` | 4.0.5-BACKPORT | à faire |
| 1.20.1 | B | 0.92.13 | 0.5.13 | aucun | aucune version exploitable (`0.0.1`) | à faire |

Autres pins 1.21.11, vérifiés sur leurs Maven : Lithium `mc1.21.11-0.21.4-fabric`, Iris `1.10.8+1.21.11-fabric`, ModMenu 17.0.1. ModMenu a des releases pour 1.21.11 (17.0.0, 17.0.1) : la note de P0c qui disait « bêta seulement » était fausse.

## Fabric Loader : plancher 0.20.1

Le loader 0.19.3 embarque Mixin 0.17.3 et MixinExtras 0.5.4. ViaFabricPlus 5.0.3 a été compilé contre Mixin 0.17.5, où `Redirect.at()` est un tableau : 167 de ses mixins `@Redirect` stockent `at` sous cette forme. MixinExtras 0.5.4 caste `at` en un seul `AnnotationNode`, d'où une `ClassCastException` (`FactoryRedirectWrapperMixinTransformer`, ligne 18) à la transformation de `Minecraft`. Le loader 0.20.1 embarque Mixin 0.17.5 et MixinExtras 0.5.5, qui lit le tableau. 0.20.0 n'a pas été testé.

Ni VFP (aucune borne `fabricloader`) ni Sodium 0.9.4 (`>=0.16.0`) ne déclarent ce plancher : il se lit dans le bytecode, pas dans `fabric.mod.json`.

Valide sur 26.2 avec le loader 0.20.1 : démarrage avec VFP 5.0.3 et Sodium 0.9.1 (orientation VFP par défaut = `RIGHT_BOTTOM`), puis monde et GUI avec Sodium 0.9.1 seul.

Le launcher (`launcher/launcher.py`, constante `LOADER_MIN`) refuse un profil `fabric-loader` sous ce plancher et prend le plus récent des profils installés pour la version (avant, il prenait le premier de la liste, souvent le plus ancien). La constante est à tenir alignée à la main avec `fabric-loader` dans `gradle/libs.versions.toml` ; lire le plancher dans le `fabric.mod.json` du jar viendra avec la résolution version → jar.

## Mixins : les configs de mods tiers restent `required:false`

Notre `depends.fabricloader` est dérivé de la version du loader épinglée. `FabricMixinVersions` en tire le niveau de compat Mixin du mod : `>=0.19.4` donne 17004, `>=0.20.0` donne 17005. Dès 17004, `MixinInfo.handleTargetError` (Mixin 0.17.5) rend fatale une cible `@Mixin` introuvable dans une config `required:true`.

`MixinPlugin` filtre Sodium, Indigo, Lithium et VFP mais pas Baritone : la config Baritone, `required:true`, faisait donc planter le client sans Baritone dès que le plancher du loader dépassait 0.19.4. Règle : toute config de mod tiers reste `required:false`, filtrée par le plugin ou non. Seule `meteor-client.mixins.json` (cibles vanilla) est `required:true`.

Corollaire pour les versions plus anciennes : une cible vanilla qui a bougé dans cette config principale est une erreur fatale, plus un WARN.

## Sodium 0.9.4 : bloqué

Le pin reste à 0.9.1, à une condition : le shim ci-dessous est le premier commit du domaine compat, et la branche n'est pas terminée tant que Sodium n'est pas remonté et le rendu Xray des fluides rétabli. Deux ruptures d'API par rapport à 0.9.1 :

- `MeshVertexConsumerMixin` : `push` devient `sodium$push` (rupture de compilation). Son comportement au runtime sur 0.9.4 n'est pas établi : le smoke ne signale aucun échec de mixin, mais ne prouve pas que ce mixin fonctionne.
- `SodiumDefaultFluidRendererMixin` : `isFluidSideExposed(BlockState, BlockState, Direction, float)` n'existe plus, remplacé par `isFullBlockFluidSideVisible`, `isFullBlockFluidSelfVisible` et `isSliceFluidSelfVisible`.

Observé avec le jar compilé contre 0.9.1 et Sodium 0.9.4 au runtime (`scripts/smoke.ps1 -SodiumVersion mc26.2-0.9.4-fabric`), avant toute sonde : l'injecteur de `isFluidSideExposed` ne trouve pas sa cible et Mixin n'écrit qu'un WARN, mais la classe garde un handler fusionné à moitié traité (`onIsFullBlockFluidSideVisible`, paramètre `@Local` non résolu). Résultat : `VerifyError: Bad local variable type` à la première jonction d'un monde, le client plante. Ce n'est pas une perte silencieuse du rendu Xray, comme on l'avait supposé.

`MixinPlugin` sonde donc la cible (nom et descripteur) dans le jar de Sodium et écarte `SodiumDefaultFluidRendererMixin` quand elle manque. Avec 0.9.4, le smoke est alors vert (écran titre, monde, GUI, aucun échec de mixin) et le démarrage écrit :

`Sodium 0.9.4+mc26.2: DefaultFluidRenderer.isFluidSideExposed(BlockState, BlockState, Direction, float) not found, SodiumDefaultFluidRendererMixin disabled: Xray fluid rendering is lost`

Avec 0.9.1 : `Sodium 0.9.1+mc26.2: Xray fluid rendering available`. Le smoke vérifie la cohérence, cible présente si et seulement si mixin appliqué. La sonde est une solution d'attente : le descripteur y est en noms Mojang, valable tant que le runtime n'est pas remappé (26.2).

Épingler gèle le problème sans le résoudre.

### Le shim (P2, premier commit du domaine compat)

Un jeu de sources par version de l'API de Sodium, compilé contre le jar de cette version seulement : `sodium091`, dans `compat/sodium/v0_9_1/src/main/java`. `main` n'a plus Sodium sur son classpath de compilation, donc le code partagé ne peut plus en dépendre. Les neuf mixins sont dans le paquet `meteordevelopment.meteorclient.mixin.sodium.v0_9_1`, listés avec ce préfixe dans `meteor-client-sodium.mixins.json`. Le jar contient leurs classes comme avant, le runtime de dev et le smoke aussi (`runtimeClasspath` de `main`, `gametestRuntimeOnly`).

Pas d'interface `ServiceLoader` pour l'instant : le décompte « 11 fichiers de `src/main` touchent Sodium » comptait les 9 mixins, `MixinPlugin` et une chaîne de texte dans `DiscordPresence`. Aucune classe partagée n'appelle l'API de Sodium, une interface n'aurait donc aucun appelant. Elle viendra le jour où du code partagé aura besoin d'une capacité de Sodium.

Reste, pour finir Sodium 0.9.4 : un jeu de sources `sodium094` avec les variantes de `MeshVertexConsumerMixin` et de `SodiumDefaultFluidRendererMixin` (les sept autres mixins sont à compiler contre 0.9.4 pour savoir s'ils sont identiques), le choix de la variante par `MixinPlugin` selon la version détectée, puis le relèvement du pin. Iris est dans le même cas que Sodium à plus petite échelle : `Xray`, `WallHack` et `GameRendererMixin` appellent `IrisApi` directement, derrière `MixinPlugin.isIrisPresent`.

### ViaFabricPlus (P2, deuxième commit du domaine compat)

Jeu de sources `viafabricplus`, dans `compat/viafabricplus/src/main/java`, compilé contre ViaFabricPlus et son API seulement : `main` ne les a plus sur son classpath. Il ne contient qu'un fichier, `GeneralSettingsMixin` (même paquet qu'avant, donc la liste des classes ne bouge pas). `MixinPlugin` ne cite que l'identifiant du mod. Le smoke garde `gametestCompileOnly(libs.viafabricplus)` : `SmokeGameTest` lit la configuration de VFP.

`sodium091` et `viafabricplus` sont créés par `compatSet` dans `build.gradle.kts`. Au runtime on n'ajoute que leurs `classesDirs` : avec `output` entier, Fabric Loader avertit que `build/resources/<nom>` est absent (ces jeux n'ont pas de ressources).

## Baritone

Le dossier `26.2` du Maven Meteor est vide ; seul `26.2-SNAPSHOT` contient un jar. Le pin `26.2-20260813.152229-1` est un snapshot horodaté, résolu par Gradle vers `26.2-SNAPSHOT:20260813.152229-1`. Risque : si le Maven purge cet horodatage, un build à froid (CI) échoue ; il faut alors repinner sur un horodatage plus récent.

La tâche `verifyPins` (branchée sur `compileJava` et `check`) compare le SHA-256 du jar résolu à `gradle/pins.sha256`. Le jar épinglé, 4 852 460 octets, a pour SHA-256 `8a2e7b71229005fd451e5f012f8b9c715e41531631a4a0a53c900a47cd852423`, identique au `.sha256` que publie le Maven Meteor pour ce fichier horodaté. Elle refuse un jar republié sous les mêmes coordonnées ou altéré, avant toute compilation (vérifié en modifiant un chiffre du fichier de pins). Elle ne protège pas d'une purge : le build à froid échoue toujours, avec une erreur de résolution et non plus de hash. Si cela arrive, deux sorties : repinner sur un horodatage plus récent et ajouter sa ligne dans `pins.sha256`, ou mettre le jar dans le dépôt (4,8 Mo) et le déclarer en `files(...)`. Le second n'est pas fait, faute de CI qui le justifie.

Isolation, non faite (budget de P2 atteint). `compileOnly(libs.baritone)` est encore dans les dépendances de `main`, ce que la règle interdit pour le code partagé. Huit fichiers importent `baritone.*` : `LocateCommand`, `BaritonePathManager`, `BaritoneSettings`, `BaritoneUtils`, `Excavator`, `InfinityMiner`, `MeteorStarscript` et `ComeCommandMixin` (celui-ci cible `baritone.command.defaults.ComeCommand`, une classe interne de Baritone et non de son API). `PathManagers` et `MeteorTextHud` ne citent que des noms. Le chemin est déjà conditionnel à la présence de la classe (`PathManagers.init`, l'enregistrement d'`Excavator` et d'`InfinityMiner` dans `Modules`, le filtre de `MixinPlugin`), mais il n'est pas isolé à la compilation : un sous-projet sans artefact Baritone pour sa version ne compilerait pas, et rien ne garantit cet artefact pour chaque version. À faire avant P4 : un jeu de sources `baritone`, ses classes derrière une interface chargée par `ServiceLoader`, et `Excavator` et `InfinityMiner` enregistrés par ce biais.

## Outils de build : versions exactes

- Loom `1.17.21`, release du Maven Fabric, jar SHA-256 `89c08938d865621172e3fb31036081399b2731a4971f599b42724b2509ff5b64`. Il remplace `1.17-SNAPSHOT`, qui résolvait déjà ce même jar (même SHA-256) mais pouvait bouger. Le plugin du mode remap, `net.fabricmc.fabric-loom-remap`, utilisé pour 1.21.11 et plus ancien, est publié à la même version.
- loom-back-compat `0.4.3`, release du Maven Kikugie (`https://maven.kikugie.dev/releases`), jar SHA-256 `5c78886d7ef216c4a2884e589eb80b50d23d853258c6ff7331aa79605dd1631f`. Déclaré dans le catalogue mais inerte jusqu'à P3 : aucun script ne l'applique encore.
- Gradle 9.9.1 par le wrapper.

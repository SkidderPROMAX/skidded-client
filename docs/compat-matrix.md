# Compatibility matrix

The table below is the candidate-pin list of the 26.2 (Meteor-based) build and of two older rows that were never built. The pins of the five `platform/` versions are in [p3-matrix.md](p3-matrix.md) and in `platform/versions/<version>/pins.sha256`. The bare `-SNAPSHOT` entries will be replaced by a timestamp when they are pinned.

| MC | Tier | Fabric API | Sodium | Baritone | ViaFabricPlus | State |
|---|---|---|---|---|---|---|
| 26.2 | A | 0.161.1+26.2 | 0.9.1 (0.9.4 blocked, see below) | `26.2-20260813.152229-1` | 5.0.3 | built, smoke green |
| 1.21.11 | A | 0.141.7+1.21.11 | 0.8.15 | `1.21.11-20260103.131549-1` | 4.4.15 | compilation measured (docs/p2-gate.md), not built |
| 1.21.4 | B | 0.119.4 | 0.6.13 | `1.21.4-SNAPSHOT` | 4.0.5-BACKPORT | to do |
| 1.20.1 | B | 0.92.13 | 0.5.13 | none | no usable version (`0.0.1`) | to do |

Other 1.21.11 pins, checked on their Maven: Lithium `mc1.21.11-0.21.4-fabric`, Iris `1.10.8+1.21.11-fabric`, ModMenu 17.0.1. ModMenu has releases for 1.21.11 (17.0.0, 17.0.1): the P0c note that said "beta only" was wrong.

## Fabric Loader: floor 0.20.1

Loader 0.19.3 ships Mixin 0.17.3 and MixinExtras 0.5.4. ViaFabricPlus 5.0.3 was compiled against Mixin 0.17.5, where `Redirect.at()` is an array: 167 of its `@Redirect` mixins store `at` in that form. MixinExtras 0.5.4 casts `at` to a single `AnnotationNode`, hence a `ClassCastException` (`FactoryRedirectWrapperMixinTransformer`, line 18) when `Minecraft` is transformed. Loader 0.20.1 ships Mixin 0.17.5 and MixinExtras 0.5.5, which reads the array. 0.20.0 was not tested.

Neither VFP (no `fabricloader` bound) nor Sodium 0.9.4 (`>=0.16.0`) declares this floor: it can be read in the bytecode, not in `fabric.mod.json`.

Validated on 26.2 with loader 0.20.1: startup with VFP 5.0.3 and Sodium 0.9.1 (default VFP orientation = `RIGHT_BOTTOM`), then world and GUI with Sodium 0.9.1 alone.

The launcher (`launcher/`, Rust) pins the loader in `matrix.rs` (`FABRIC_LOADER = "0.20.1"`) and asks the Fabric meta service for exactly that version (the Ornithe meta service for 1.8.9), so it never resolves an older loader. The constant must be kept aligned by hand with `fabric-loader` in `gradle/libs.versions.toml` and with the `pins.sha256` files.

## Mixins: third-party mod configs stay `required:false`

Our `depends.fabricloader` is derived from the pinned loader version. `FabricMixinVersions` derives the mod's Mixin compat level from it: `>=0.19.4` gives 17004, `>=0.20.0` gives 17005. From 17004 on, `MixinInfo.handleTargetError` (Mixin 0.17.5) makes a missing `@Mixin` target in a `required:true` config fatal.

`MixinPlugin` filters Sodium, Indigo, Lithium and VFP but not Baritone: the Baritone config, `required:true`, therefore crashed the client without Baritone as soon as the loader floor went above 0.19.4. Rule: every third-party mod config stays `required:false`, whether or not the plugin filters it. Only `meteor-client.mixins.json` (vanilla targets) is `required:true`.

Corollary for older versions: a vanilla target that moved in this main config is a fatal error, no longer a WARN.

## Sodium 0.9.4: blocked

The pin stays at 0.9.1, on one condition: the shim below is the first commit of the compat domain, and the branch is not finished until Sodium is bumped and Xray fluid rendering is restored. Two API breaks compared to 0.9.1:

- `MeshVertexConsumerMixin`: `push` becomes `sodium$push` (compilation break). Its runtime behaviour on 0.9.4 is not established: the smoke test reports no mixin failure, but does not prove that this mixin works.
- `SodiumDefaultFluidRendererMixin`: `isFluidSideExposed(BlockState, BlockState, Direction, float)` no longer exists, replaced by `isFullBlockFluidSideVisible`, `isFullBlockFluidSelfVisible` and `isSliceFluidSelfVisible`.

Observed with the jar compiled against 0.9.1 and Sodium 0.9.4 at runtime (`scripts/smoke.ps1 -SodiumVersion mc26.2-0.9.4-fabric`), before any probe: the injector for `isFluidSideExposed` does not find its target and Mixin only writes a WARN, but the class keeps a half-processed merged handler (`onIsFullBlockFluidSideVisible`, unresolved `@Local` parameter). Result: `VerifyError: Bad local variable type` the first time a world is joined, and the client crashes. It is not a silent loss of Xray rendering, as had been assumed.

`MixinPlugin` therefore probes the target (name and descriptor) in the Sodium jar and drops `SodiumDefaultFluidRendererMixin` when it is missing. With 0.9.4, the smoke test is then green (title screen, world, GUI, no mixin failure) and startup writes:

`Sodium 0.9.4+mc26.2: DefaultFluidRenderer.isFluidSideExposed(BlockState, BlockState, Direction, float) not found, SodiumDefaultFluidRendererMixin disabled: Xray fluid rendering is lost`

With 0.9.1: `Sodium 0.9.1+mc26.2: Xray fluid rendering available`. The smoke test checks consistency: target present if and only if the mixin is applied. The probe is a stopgap: the descriptor in it uses Mojang names, valid as long as the runtime is not remapped (26.2).

Pinning freezes the problem without solving it.

### The shim (P2, first commit of the compat domain)

One source set per version of the Sodium API, compiled against the jar of that version only: `sodium091`, in `compat/sodium/v0_9_1/src/main/java`. `main` no longer has Sodium on its compile classpath, so shared code can no longer depend on it. The nine mixins are in the package `meteordevelopment.meteorclient.mixin.sodium.v0_9_1`, listed with that prefix in `meteor-client-sodium.mixins.json`. The jar contains their classes as before, and so do the dev runtime and the smoke test (`runtimeClasspath` of `main`, `gametestRuntimeOnly`).

No `ServiceLoader` interface for now: the count "11 files of `src/main` touch Sodium" included the 9 mixins, `MixinPlugin` and a text string in `DiscordPresence`. No shared class calls the Sodium API, so an interface would have no caller. It will come the day shared code needs a Sodium capability.

What remains to finish Sodium 0.9.4: a `sodium094` source set with the variants of `MeshVertexConsumerMixin` and `SodiumDefaultFluidRendererMixin` (the other seven mixins have to be compiled against 0.9.4 to know whether they are identical), `MixinPlugin` choosing the variant according to the detected version, then raising the pin. Iris is in the same situation as Sodium on a smaller scale: `Xray`, `WallHack` and `GameRendererMixin` call `IrisApi` directly, behind `MixinPlugin.isIrisPresent`.

### ViaFabricPlus (P2, second commit of the compat domain)

Source set `viafabricplus`, in `compat/viafabricplus/src/main/java`, compiled against ViaFabricPlus and its API only: `main` no longer has them on its classpath. It contains a single file, `GeneralSettingsMixin` (same package as before, so the class list does not change). `MixinPlugin` only mentions the mod id. The smoke test keeps `gametestCompileOnly(libs.viafabricplus)`: `SmokeGameTest` reads the VFP configuration.

`sodium091` and `viafabricplus` are created by `compatSet` in `build.gradle.kts`. At runtime only their `classesDirs` are added: with the whole `output`, Fabric Loader warns that `build/resources/<name>` is missing (these sets have no resources).

## Baritone

The `26.2` folder of the Meteor Maven is empty; only `26.2-SNAPSHOT` contains a jar. The pin `26.2-20260813.152229-1` is a timestamped snapshot, resolved by Gradle to `26.2-SNAPSHOT:20260813.152229-1`. Risk: if the Maven purges that timestamp, a cold build (CI) fails; the pin then has to move to a more recent timestamp.

The `verifyPins` task (hooked to `compileJava` and `check`) compares the SHA-256 of the resolved jar with `gradle/pins.sha256`. The pinned jar, 4,852,460 bytes, has SHA-256 `8a2e7b71229005fd451e5f012f8b9c715e41531631a4a0a53c900a47cd852423`, identical to the `.sha256` that the Meteor Maven publishes for this timestamped file. It rejects a jar republished under the same coordinates or tampered with, before any compilation (checked by changing one digit of the pins file). It does not protect against a purge: a cold build still fails, with a resolution error rather than a hash error. If that happens, there are two ways out: re-pin to a more recent timestamp and add its line to `pins.sha256`, or put the jar in the repository (4.8 MB) and declare it with `files(...)`. The second is not done, for lack of a CI that justifies it.

Isolation, not done (P2 budget reached). `compileOnly(libs.baritone)` is still in the dependencies of `main`, which the rule forbids for shared code. Eight files import `baritone.*`: `LocateCommand`, `BaritonePathManager`, `BaritoneSettings`, `BaritoneUtils`, `Excavator`, `InfinityMiner`, `MeteorStarscript` and `ComeCommandMixin` (the latter targets `baritone.command.defaults.ComeCommand`, an internal Baritone class and not part of its API). `PathManagers` and `MeteorTextHud` only mention names. The path is already conditional on the presence of the class (`PathManagers.init`, the registration of `Excavator` and `InfinityMiner` in `Modules`, the `MixinPlugin` filter), but it is not isolated at compile time: a subproject without a Baritone artifact for its version would not compile, and nothing guarantees such an artifact for every version. To do before P4: a `baritone` source set, its classes behind an interface loaded by `ServiceLoader`, and `Excavator` and `InfinityMiner` registered through it.

## Build tools: exact versions

- Loom `1.17.21`, release from the Fabric Maven, jar SHA-256 `89c08938d865621172e3fb31036081399b2731a4971f599b42724b2509ff5b64`. It replaces `1.17-SNAPSHOT`, which already resolved to this same jar (same SHA-256) but could move. The remap-mode plugin, `net.fabricmc.fabric-loom-remap`, used for 1.21.11 and older, is published at the same version.
- loom-back-compat `0.4.3`, release from the Kikugie Maven (`https://maven.kikugie.dev/releases`), jar SHA-256 `5c78886d7ef216c4a2884e589eb80b50d23d853258c6ff7331aa79605dd1631f`. Declared in the catalog but inert until P3: no script applies it yet.
- Gradle 9.9.1 through the wrapper.

## Optimization mods

One list drives everything: `compat/mods.json` (schema 1). Each entry has the Modrinth download URL, the SHA-512 and size of the jar, its license and its role (`required` or `optimization`). The launcher reads it (embedded at build time, overridable by `<data folder>/mods.json`) and verifies the SHA-512 of every download. Gradle reads the entries marked `dev_runtime` and puts them on the runtime classpath of `platform/` versions, where `verifyPins` checks their SHA-256 against `platform/versions/<version>/pins.sha256`. Everything is Fabric-only; every third-party mixin config stays `"required": false`.

Retained (GPL-3.0 compatible licenses, a real addition to the build, a smoke run where marked):

| MC | Fabric API (required) | Lithium (LGPL-3.0-only) | FerriteCore (MIT) | ImmediatelyFast (LGPL-3.0-or-later) | Smoke with all of them |
|---|---|---|---|---|---|
| 26.2 | 0.161.1+26.2 | `mc26.2-0.25.2-fabric` | 9.0.0-fabric | 1.16.5+26.2-fabric | not run (hashes checked by the launcher only; not in the root `verifyPins`) |
| 1.21.11 | 0.141.7+1.21.11 | 0.21.4 | 8.2.0 | 1.14.3+1.21.11 | green, render hash unchanged |
| 1.20.4 | 0.97.3+1.20.4 | 0.12.1 | 6.0.3 | 1.5.5+1.20.4 | green, render hash unchanged |
| 1.16.5 | 0.42.0+1.16 | 0.6.6 | 2.1.1 | no build | green, render hash unchanged |
| 1.16.1 | 0.18.0+build.387-1.16.1 | none pinned | none pinned | no build | no mods beyond the Fabric API |
| 1.8.9 | none exists | none | none | none | no mods |

The render hash is the one of `docs/p3-gate/render.txt` (`text-hash=a89a9ea4296f09b`).

Sodium is compatibility-tested. It was run on top of the three mods above, with the Fabric API where the version needs it, and the smoke was green with the same render hash: 1.21.11 with Sodium 0.8.15 (`GuiGraphics`), 1.20.4 with 0.5.8 (`GuiGraphics`), 1.16.5 with 0.2.0 (`PoseStack`, no Fabric API). 26.2 is covered by the Sodium section above. Sodium's Modrinth license is PolyForm Shield 1.0.0 (0.6 and later; 0.5.8 and 0.2.0 declare LGPL-3.0-only), which is not GPL-compatible for redistribution, so this project never ships it. Since launcher 1.0.3 it is an optimization entry of `mods.json` for 26.2, 1.21.11, 1.20.4 and 1.16.5: the launcher downloads it from Modrinth's CDN, as for every other mod, only when the Optimization mods switch is on. It is not part of the development runtime (`dev_runtime: false`). Indium is not needed: the platform renderers do not use FRAPI, and Sodium 0.6.0 and later has its own implementation. Run an experiment with `scripts/smoke-matrix.ps1 -Version <v> -ExtraMods "<group:artifact:version>,..."` (evidence goes to `platform/build/smoke/<v>-extra`; extra mods are not pinned). On 1.16.5, the Maven Fabric API 0.42.0+1.16 pulls a second Fabric Loader onto the classpath ("duplicate fabric loader classes"), so that run used Sodium alone.

Rejected:

| Mod | Reason |
|---|---|
| Krypton | LGPL-3.0-only, but the gain on a client is negligible and it touches the Netty pipeline that ViaFabricPlus also uses; not validated. |
| MoreCulling | GPL-3.0-only, but needs Cloth Config as an extra required dependency and has no measured benefit here. |
| EntityCulling | tr7zw Protective License, not GPL-compatible. |
| Indium | Apache-2.0, but no builds for 26.2 or 1.21.11 and not needed with Sodium 0.6.0 or later. |
| Iris | LGPL-3.0-only, but it hard-requires Sodium. |
| Patcher / PolyPatcher (1.8.9) | Forge-only, CC-BY-NC-SA-4.0; cannot load on Fabric/Ornithe. |
| FoamFix (1.8.9) | Forge-only, license unclear. |
| OptiFine / OptiFabric (1.8.9) | Not redistributable, and it replaces the fixed-function renderer that `LegacyRenderer2D` draws through. |

1.8.9 has no Fabric build of any of the nine candidates. Fabric-side legacy mods exist (for example phosphor-legacy, alternate-current, ksyxis); none was evaluated against the smoke, so none is retained.

Versions pinned for 26.2 are not smoke-validated: the root build compiles against the Lithium pin `mc26.2-0.25.2-fabric` (the Meteor mixins target it), and FerriteCore and ImmediatelyFast for 26.2 were only downloaded and hash-checked.

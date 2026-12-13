# Version audit

Where each Minecraft version of Skidded Client stands, compared with how LiquidBounce handles versions. Facts about LiquidBounce were read from its public GitHub repository and website on 2026-12-12; they change as that project moves. Facts about this repository were checked in the working tree on the same day.

## How LiquidBounce handles versions

| Aspect | LiquidBounce (`CCBlueX/LiquidBounce`) |
|---|---|
| Default branch | `main` (renamed from `nextgen`; `nextgen` redirects to it). 88 branches, almost all feature/fix topics. |
| Branch per Minecraft version | None. The only version-related branch is `legacy` (Forge, 1.8.9, MCP stable_22, discontinued; last release b100, 2025-03-02). |
| Tags | `v0.x` tags for the current Fabric line (v0.1.0 for 1.20.4 up to v0.43.0 for 26.3) and `b67`..`b100` for `legacy`. The Minecraft version of an old release is whatever `gradle/libs.versions.toml` said at that tag. |
| Versions in the repository head | One: 26.3, bumped in place by "version: X" commits. Older versions exist only as tags and are marked "Discontinued" on the download page. |
| Module split | Single Gradle project: no `include(...)` in `settings.gradle.kts`, no Stonecutter. Source sets `main`, `test`, `gametest`, `gametestHarness` of the same project; `src-theme/` is a Svelte UI built by a Gradle plugin. |
| Mixins | One `liquidbounce.mixins.json` (184 client mixins, including `@Pseudo` ones for Sodium and Lithium). No per-version mixin config. |
| Toolchain | Fabric Loom, Fabric Loader, Fabric API, Kotlin and JDK 25 pinned in the version catalog. Mojang mappings since 1.21.11 (Yarn before). |
| Old servers | Not by running an old client: by protocol emulation with ViaFabricPlus on the current client. |
| License | GPL-3.0. |
| 1.12.2, 1.16.1, 1.16.5 | No branch, tag or release found. |

### Structural gap

LiquidBounce `main` is a modern, Fabric-only client for one Minecraft version at a time. Its 1.8.9 client is the legacy Forge branch, which is discontinued and shares no code with `main`. Skidded Client takes the opposite approach: a shared Java 8 core (`skidded.core`) with per-version hosts, mixins and renderers selected by Stonecutter in `platform/`, so five older versions are built from one tree, plus the 26.2 client built by the root project. The 1.8.9 build is Fabric on Ornithe (Feather gen2 mappings), not Forge, so none of LiquidBounce's `legacy` code or mixins apply to it, and no Fabric API exists for 1.8.9.

## Per-version state

State: OK = built, started to the title screen with the platform loaded and the mixins applied, checked against the baselines; partial = something announced is not wired or not checked; missing = announced but not wired.

| Version | Present | LiquidBounce branch/tag | Files actually wired | Build/smoke proof | State | Gap |
|---|---|---|---|---|---|---|
| 26.2 | root build, `src/` | `v0.39.0`, `v0.40.0` (tags only, discontinued; `main` is 26.3) | whole Meteor-based client; Fabric API 0.161.1; Lithium, FerriteCore, ImmediatelyFast in `compat/mods.json` | `./gradlew build` successful (2026-12-12, `verifyPins` included); gate cell 26.2: build, smoke with no mod, with Sodium and with Sodium + ViaFabricPlus, 1,393-class baseline, source fingerprint, all green | OK | The platform modules are not part of this build. Lithium, FerriteCore and ImmediatelyFast are hashed in `compat/mods.json` but not run; Baritone is still `compileOnly` (see `docs/compat-matrix.md`). |
| 1.21.11 | `platform/versions/1.21.11` (Stonecutter reference) | `v0.35.3`, `v0.36.0`, `v0.37.0` (tags) | 8 mixins, `GuiGraphics` renderer; 168 lines in 8 files | smoke verdict 0 (render hash `a89a9ea4296f09b`, mixins and modules ok), also with Lithium, FerriteCore, ImmediatelyFast; `coreCheck` 3367 checks under JDK 21; class baseline `docs/p3-gate/classes-1.21.11.txt` | OK | Behavior in a world is not checked. |
| 1.20.4 | `platform/versions/1.20.4` | `v0.1.0`..`v0.4.1` (tags) | 8 mixins, `GuiGraphics` renderer; 164 lines | smoke verdict 0, same render hash; `coreCheck` 3367 under JDK 17; baseline `classes-1.20.4.txt` | OK | Same. |
| 1.16.5 | `platform/versions/1.16.5` | none found | 8 mixins, `PoseStack` renderer; 162 lines | smoke verdict 0, same render hash; `coreCheck` 3367 under JDK 8; baseline `classes-1.16.5.txt` | OK | Same. |
| 1.16.1 | `platform/versions/1.16.1` | none found | 8 mixins, `PoseStack` renderer; 162 lines | smoke verdict 0, same render hash; `coreCheck` 3367 under JDK 8; baseline `classes-1.16.1.txt` | OK | No optimization mod is pinned for 1.16.1; only the Fabric API is wired. Behavior in a world is not checked. |
| 1.8.9 | `platform/versions/1.8.9`, Stonecutter target `version("1.8.9").buildscript("build.ornithe.gradle.kts")` | `legacy` branch, tags `b67`..`b100` (Forge, discontinued; not the same toolchain) | 11 files, 622 lines: the 8 mixins plus `ClientHost`, `ClientPacketPort`, `LegacyRenderer2D` | smoke verdict 0, same render hash, mixin line lists the Feather targets (`net.minecraft.client.Minecraft`, `ClientPlayerInteractionManager`, `LocalClientPlayerEntity`, `GameGui`, `ChatGui`, `TitleScreen`, `ClientPlayNetworkHandler`) with `failed=[]`; `coreCheck` 3367 under JDK 8; baseline `classes-1.8.9.txt` | OK | No Fabric API, no optimization mod (none has a Fabric build for 1.8.9); the launcher resolves Fabric Loader through the Ornithe meta service instead of the Fabric one. |

All five platform versions share the toolchain rule: every jar the build resolves (Loader, intermediary or Calamus, Feather, optimization mods) is listed with its SHA-256 in `platform/versions/<version>/pins.sha256` and checked by `verifyPins`. Fabric Loader is 0.20.1 everywhere.

## 1.8.9 specifically

- Stonecutter target: present in `platform/settings.gradle.kts`, built by `build.ornithe.gradle.kts` (Ornithe/Ploceus plugin, Feather gen2 `1.8.9+build.2`, Calamus intermediary gen2 `1.8.9`).
- Toolchain pinned: Loader, Feather and Calamus hashes in `platform/versions/1.8.9/pins.sha256`.
- Sources are real: 11 files, 622 lines, none of them stubs.
- `coreCheck` runs the shared core under Java 8, the game's JDK for this version.
- Smoke passes: the game starts to the title screen, `skidded_platform` loads, the mixin line lists `failed=[]`.
- Mixin targets: every target class named in `docs/p3-gate/modules-1.8.9.txt` is a Feather class that exists in the pinned mappings, since the mixins apply at run time without failure.
- Not checked: a world session, and any code path past the title screen.

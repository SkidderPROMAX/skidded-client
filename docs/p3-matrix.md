# Version matrix (P3)

The matrix lives in `platform/`, a Gradle build independent of the root build (Meteor client, 26.2). The root build, `scripts/gate.ps1` and `scripts/smoke.ps1` do not see it: 26.2 is admitted before P3 and stays off the matrix axis (its list of 1,393 classes becomes a gate cell in P3d).

```
.\gradlew.bat -p platform build                      # the five versions: compilation, remapped jar, verifyPins
.\gradlew.bat -p platform :1.8.9:verifyPins          # one version
.\gradlew.bat -p platform :1.8.9:coreCheck           # the strict Java 8 core, run under the game's JDK
.\scripts\smoke-matrix.ps1 -Version 1.8.9            # the game starts up to the title screen, draws the render probe, reads the screen, then stops (dedicated Windows desktop)
.\scripts\gate-matrix.ps1                           # the matrix gate: every cell, 26.2 included (4 minutes)
.\scripts\gate-matrix.ps1 -Versions 1.8.9 -Only build,classes   # a subset of cells
```

## Matrix (closed)

| Version | Family | Plugin | Mappings | Game Java | `--release` | Render engine | Smoke (menu, host, render, mixins, modules) |
|---|---|---|---|---|---|---|---|
| 1.21.11 | modern, reference | Loom 1.17.21 | Mojang | 21 | 21 | `GuiGraphics` | green, 19 s |
| 1.20.4 | modern, compat | Loom 1.17.21 | Mojang | 17 | 17 | `GuiGraphics` | green, 20 s |
| 1.16.5 | intermediate | Loom 1.17.21 | Mojang | 8 | 8 | `PoseStack` | green, 19 s |
| 1.16.1 | intermediate (RSG meta) | Loom 1.17.21 | Mojang | 8 | 8 | `PoseStack` | green, 18 s |
| 1.8.9 | legacy | Loom 1.17.21 + Ploceus 1.17.9 (Ornithe) | Feather gen2 `1.8.9+build.2` | 8 | 8 | fixed-function | green, 16 s |

The game's Java and `--release` come from the Minecraft version (`requiredJava` in each `build.*.gradle.kts`), never from a constant. The code is compiled by a JDK 21 (`--release` does not exist before JDK 9) and the game is launched by a JDK of the required level, provided by the foojay resolver.

**Admission rule.** A version only enters the matrix with: pinned loader, hash of its toolchain jars checked by `verifyPins`, green build, green smoke (menu, packet host, render probe, mixin targets, module manager). No half-added version stays in the tree. A version's "gate cell" is the set of its cells in `scripts/gate-matrix.ps1` (see "Matrix gate"); its `admission` cell is red for a folder, a declaration, a pin or a baseline that lacks its counterparts.

## Adding a version

1. `version("<mc>").buildscript(...)` in `platform/settings.gradle.kts`, a `["<mc>"]` table in `platform/stonecutter.properties.toml`.
2. Three dedicated mixins in `platform/versions/<mc>/src/main/java/skidded/platform/mixin/`: `TitleScreenMixin` (menu reached, probe drawing), `DisplayMixin` (end of frame) and `TickMixin` (`Minecraft.tick`, end of tick). A host too: `host/ClientHost.java` (Feather names, a file specific to 1.8.9) or the branch of `platform/src/main/java/skidded/platform/host/ClientHost.java` that covers the version (Mojang names, `//? if` thresholds); see `docs/p3-modules.md`. A mixin is never shared between families. A version that has none of the three render engines needs its own (see "Rendering"). For an unknown set of mappings, read the class name with `javap` in the remapped jar under `platform/.gradle/loom-cache` (the path exceeds 260 characters under OneDrive: a tool without the `\\?\` prefix cannot open it, Java can).
3. `platform/versions/<mc>/pins.sha256`: one SHA-256 per coordinate listed in `extra["pins"]`, cross-checked with the `.sha256` published next to the jar on the original Maven.
4. `.\gradlew.bat -p platform :<mc>:build`, then `.\scripts\smoke-matrix.ps1 -Version <mc>`.
5. The expected bytecode major in `$bytecode` of `scripts/gate-matrix.ps1` (52 for Java 8, 61 for 17, 65 for 21), then `.\scripts\gate-matrix.ps1 -Versions <mc> -Only classes,smoke,modules -Accept` to write `docs/p3-gate/classes-<mc>.txt` and `docs/p3-gate/modules-<mc>.txt` (review them: the `modules` line states the host's capabilities and the enabled or refused modules) and `-Only admission` to check that the version is complete.

## Strict Java 8 core (`skidded.core`, P3b)

The core is `platform/src/main/java/skidded/core/**`: the same text for all five versions, with no Minecraft, Fabric or Mixin type. The checks are in `platform/src/coreCheck/java/skidded/core/CoreCheck.java`, which is not shipped in the jar.

| Package | Content | Contract |
|---|---|---|
| `skidded.core` | `Identifier` | immutable `namespace:path`, same character sets as Minecraft, no registry (valid under 1.8.9) |
| `math` | `Vec3`, `BlockPos`, `Rotation`, `MathUtil` | immutable values; Minecraft's angle convention (yaw 0 towards +z, pitch -90 upwards); `floor` rounds down, `wrapDegrees` into [-180, 180) |
| `text` | `Text`, `Style`, `LegacyColor` | styled pieces without inheritance; `toLegacy()` gives the `§` codes of 1.8.9 (closest colour among the 16), `parseLegacy()` reads them back |
| `event` | `EventBus`, `CancellableEvent` | subscription by exact class, priorities then subscription order, listener exception isolated, no reflection at emit time |
| `schedule` | `Scheduler` | ticks driven by the host; `runLater` usable from any thread: it is the bridge from the network thread to the main thread |
| `config` | `Setting`, `Config` | typed, bounded settings; sorted file, atomic write; a key that no setting declares (module of another version) is kept and rewritten |
| `net` | `PacketPort`, `PlayerAction`, `PacketEvent` | sending chat and actions (sprint, sneak); the packet event has no producer yet |
| `render` | `Renderer2D`, `PixelGrid`, `RenderProbe` | the 2D drawing interface (rectangle, text, GUI screen size) that each engine implements, pixel reading, and the probe that checks both; see "Rendering" |

**Checks, per version.**
- `verifyCore` compiles the core alone: no classpath, `--release 8`, `-Xlint:all,-options -Werror`. It also rejects any Stonecutter directive in the core: what is checked is what ships everywhere. It is hooked to `compileJava`. Negative trials, all red: `net.minecraft` import, `var`, `List.of` (Java 9 API), `//?` directive, redundant cast.
- `coreCheck` runs `CoreCheck` under the game's JDK (8 for 1.8.9, 1.16.1, 1.16.5; 17 for 1.20.4; 21 for 1.21.11), compiled at the version's `--release`, with only the mod's classes on the classpath: a core that needed Minecraft would fail with `NoClassDefFoundError`. Hooked to `check`, hence to `build`. A false condition gives exit code 1.
- Measurement: **227 checks ok** under java 8, 8, 8, 17, 21; `gradlew -p platform build` in 5 to 10 s once the caches are warm.

**Packet hosts.** `skidded.platform.host.ClientPacketPort` exists under the same name in every version. The names come from a `javap` on each version's remapped jar.
- 1.8.9 (Feather), dedicated file: `ClientPlayNetworkHandler.sendPacket` (NetHandlerPlayClient) sends `PlayerMovementActionC2SPacket(Entity, Action)` (C0BPacketEntityAction); chat through `LocalClientPlayerEntity.sendChat`.
- 1.16.1, 1.16.5, 1.20.4, 1.21.11 (Mojang names), a single shared file with two directive gaps (under 20 lines): chat (`LocalPlayer.chat` before 1.19.1, `connection.sendChat` and `sendCommand` after) and sneaking (`PRESS_SHIFT_KEY` before 1.21.2; from 1.21.2 the `Action` enum no longer has these constants and sneaking goes through `ServerboundPlayerInputPacket(Input)`).
- At the menu, the smoke test loads the host and prints `[skidded-smoke] packet-port connected=false`. Proven: the host loads and the remapped names of `isConnected()` resolve. Not proven: `sendChat` and `sendAction` are only checked by compilation and remap, not in a game.

## Rendering (P3c): three engines, one interface

The core does not draw: it talks to `skidded.core.render.Renderer2D` (`fillRect`, `drawText`, `textWidth`, `fontHeight`, `guiWidth`, `guiHeight`, `guiScale`; GUI pixels, ARGB colours). Each family has its engine, and none tries to hide the other: all they share is this interface.

| Engine | Versions | File | Game calls |
|---|---|---|---|
| fixed-function | 1.8.9 | `versions/1.8.9/.../render/LegacyRenderer2D.java` (dedicated) | `GuiElement.fill`, `TextRenderer.draw`, `Window` (scale) |
| `PoseStack` | 1.16.1, 1.16.5 | `src/main/.../render/PoseStackRenderer2D.java` (shared, guard `>=1.16 <1.20`) | `GuiComponent.fill(PoseStack, ...)`, `Font.draw(PoseStack, ...)` |
| `GuiGraphics` | 1.20.4, 1.21.11 | `src/main/.../render/GuiGraphicsRenderer2D.java` (shared, guard `>=1.20`) | `GuiGraphics.fill`, `GuiGraphics.drawString` |

The engine is built in the `TitleScreen.render` hook (end of method) of each version, with the render object that the game passes there (`PoseStack` or `GuiGraphics`; 1.8.9 has none). The two shared files are written for the state of the active version (1.16.5): `PoseStackRenderer2D` is active there, `GuiGraphicsRenderer2D` is commented out there by Stonecutter.

**Probe.** `RenderProbe` draws a 24 by 16 magenta rectangle at (4, 4), then at (4, 24) an opaque black frame carrying the white text "Skidded 0123", without shadow. It checks the pixels actually displayed: read by `glReadPixels` (`FramebufferReader`, common to LWJGL 2 and 3) on `GL_BACK`, at the head of `Minecraft.updateDisplay` (1.8.9) or `Window.updateDisplay` (the others, `DisplayMixin`), hence a complete frame with buffers not yet swapped. The rectangle must be exact, and the text must contain only white and black. Printed line: `render rect=ok text-pixels=N text-other=M text-hash=H ok`, where `H` is the 64-bit FNV-1a fingerprint of the text mask.

**Measurement, five versions, dedicated desktop: the same line.**

```
render rect=ok text-pixels=628 text-other=0 text-hash=a89a9ea4296f09b ok
```

`scripts/smoke-matrix.ps1` requires this line (red otherwise) and writes it to `platform/build/smoke/<version>/render.txt`. The comparison between versions is done by the matrix gate (P3d). Under 1.21.11, the GUI is deferred (`GuiGraphics` accumulates commands drawn at the end of the frame): the read at the head of `Window.updateDisplay(TracyFrameCapture)` nevertheless sees the result.

**Limits.** The probe waits 120 frames after the menu before drawing (`SETTLE_FRAMES`): the fade of the loading logo and that of the title widgets would cover the drawing. 120 is enough in the measurements, not proven; after 600 frames (`FRAME_LIMIT`) without drawing, the line is `render timeout` and the smoke test is red. The probe proves rectangle and text without antialiasing at the GUI scale of the smoke window (not printed; the same pixel count on the five versions implies it is identical); neither gradients, nor transparency, nor other GUI scales are covered.

## Matrix gate (P3d)

`scripts/gate-matrix.ps1`: one cell per (version, check). A red cell makes it exit 1: the phase is not done. Run it before every commit that touches `platform/`, `scripts/` or `docs/p3-*`. Four minutes in all: 104 s for the five versions, 125 s for the 26.2 column.

| Cell | Scope | Check |
|---|---|---|
| `admission` | matrix | `settings.gradle.kts`, `platform/versions/*`, the script's bytecode oracle, `pins.sha256` and the class baseline designate exactly the same versions (no half-added version) |
| `plugins` | matrix | SHA-256 of the Stonecutter, Loom, Ploceus and foojay jars in the Gradle cache = `platform/plugins.sha256`; every cached copy must be the pin |
| `refresh` | matrix | `Refresh active project` changes none of the 138 sources; Stonecutter's active version is `vcsVersion` |
| `pins` | version | `verifyPins --rerun` |
| `core` | version | `verifyCore --rerun`, then `coreCheck --rerun` under the game's JDK (1,210 checks) |
| `build` | version | `:<v>:build` |
| `classes` | version | the jar's class list is `docs/p3-gate/classes-<v>.txt` (124 classes per version, only the render engine, the host and the mixins differ); the major of each class, read from the jar, is 52 (1.8.9, 1.16.1, 1.16.5), 61 (1.20.4) or 65 (1.21.11) |
| `smoke` | version | `smoke-matrix.ps1`: exit 0, menu, packet host, render probe, `mixins ... ok` (every target of the mixin config loads: each is forced by `Class.forName`, because a mixin is only applied or fails when its target loads), `chat-in received=1 ok` (a chat message pushed at the menu reaches the modules once, and only once: the incoming chat hook is applied and reads the right text), `host input=ok idle=ok` (the host holds a key and releases it: `isDown` reads it back, on the game options; outside a game, `player()`, `entities()`, `block()`, `crosshair*()`, `latencyMillis()` and `container()` answer "nothing" instead of throwing, because a module active from the menu must not crash the game), `modules ... errors=0 ticked=yes ok` (the manager enables what the range and the host allow, refuses the rest, recomputes the rule independently, and the game ticks at least 5 times during the trial) |
| `render` | matrix | the render lines of the five versions are identical and equal to `docs/p3-gate/render.txt` |
| `modules` | version | the four smoke lines `mixins`, `chat-in`, `host` and `modules` are equal to `docs/p3-gate/modules-<v>.txt`: same mixin targets, same host capabilities, same enabled and refused modules (with the reason, range or capability) |
| `root` | 26.2 | `scripts/gate.ps1` replayed as is: its four steps are the cells `build`, `smoke` (bare, Sodium, Sodium+Vfp), `fingerprint` (root sources against 1.21.11: 1,071 errors, 217 fingerprints) and `classes` (1,393) of the 26.2 column |

**Baselines.** `-Accept` rewrites `classes-<v>.txt`, `render.txt` and `modules-<v>.txt`; the delta is justified in the commit message. It never covers for a wrong bytecode level. The "exactly -144" invariants of the P2 gate do not apply to version 1.21.11: each version has its list, and 26.2 keeps its own (1,393) through the `root` cell.

**The gate rejects (negative trials, each restored afterwards).** A tampered pin (`verifyPins` fails); a tampered plugin hash; a truncated class baseline; a changed expected major (48 classes outside the major); `--release 21` forced under 1.8.9 (`coreCheck` throws `UnsupportedClassVersionError` under JDK 8: red build; the `core` cell sees it first, the major read from the jar is the second barrier, and the only one that sees a `--release` that is too low); Stonecutter left in the 1.20.4 state with the marker at 1.16.5 (the refresh modifies 3 sources); an `//? if` block without a closing (Stonecutter rejects it); a version that renders 627 pixels instead of 628; a different render baseline; a missing `render.txt`; a `platform/versions/1.12.2` folder without pin or baseline; the 26.2 class baseline truncated (26.2 cell red, exit 1); a tampered `modules` baseline (`ticked=no`) or a missing one (the `modules` cell and the `admission` cell turn red); a mixin whose target method does not exist, under 1.16.5 (the class is loaded from the menu: the game crashes, smoke red) and under 1.21.11 (`ClientPacketListener` is not loaded at the menu: only the audit sees it, `failed=[...ClientPacketListener:RuntimeException] KO`); the incoming chat hook neutralised (`chat-in received=0 KO`). On the `coreCheck` side, three mutations of the module code are seen: the order of the two position draws of `BastionLocator` swapped, the bastion type inverted, the gravity of `PearlPhase` at 0.04 instead of 0.03; and, for the combat modules, six others: an animal target accepted by `Targets.hostile`, the fractional phase of `AutoClicker` lost (160 clicks instead of 180 to 220 over 400 ticks), water no longer stopping `CritAura`, `HitSelect` cancelling at `hurtTime >= maxhurt` instead of `>`, `Reach` without a rising edge (attack on activation, button held), the factor of `LagCompensation` ignored (13 instead of 12); and, for the farm modules, ten others: a crop harvested one age too early, a seedling placed without air above, the stone and iron ranks swapped, the hunger threshold made exclusive, the bobber steal taken for a key, the per-animal pause removed, the stack to move never picked up by `ChestOrganizer`, its guard against an already well-placed stack removed (6 clicks instead of 3), the click cap of `ShulkerUnload` removed (150 clicks instead of 54), the at-threshold health not stopped in `XpFarmLoop` (each restored afterwards; an eleventh, `!first || second` replaced by `second`, is equivalent (the two slots are never empty together) and is not counted).

**What the gate does not see.** No game is joined: `sendChat` and `sendAction` are only checked by compilation; the render probe covers only one GUI scale; plugin jars are checked in the cache, not at download (a build run outside the gate already executes the jar it finds); the wrapper's Gradle distribution has no hash in `gradle-wrapper.properties`.

**Smoke without a display.** The dedicated Windows desktop of `smoke-matrix.ps1` is the equivalent of xvfb: no window on the user's desktop, no dependency on focus. xvfb itself has not been tried: this machine has no Linux (`wsl.exe`: subsystem not installed), and `smoke-matrix.ps1` is Windows-specific. On a Linux CI, the same `runClient -Pskidded.smoke` under `xvfb-run` remains to be written and measured.

## Measured tooling facts

- **`remapJar` can fail once in five versions in parallel.** `Failed to remap ... java.lang.RuntimeException: Failed to create service instance` under `:1.16.1:remapJar` (P3e, one case in about thirty builds); the same task rerun alone passes. The gate's `build` cell is then red and the detail points to `platform\build\gate\gradle.log`: rerunning the gate is enough. Cause not analysed.
- **Matrix gate: `--continue` and `--rerun`.** A single Gradle call for all versions (`--continue --console=plain`, tasks `:<v>:verifyPins --rerun`, etc.); the state of each task comes from the line `> Task :<v>:<task>` (no suffix = executed, `FAILED`, `UP-TO-DATE`, absent = not executed, hence red). `scripts/gate.ps1` is replayed in the same process with `6>&1`: through `powershell -File`, a list `a,b` arrives as a single string, and a step's red detail spans several lines in a single message (regex `(?s)`).

- **Stonecutter, directives.** Nested conditions work (the inner `/* */` block of an inactive block is rewritten as `/^ ^/`). A condition can wrap a whole file: this is how the shared `ClientPacketPort` is inactive under 1.8.9. No Javadoc (`/** */`) in a conditional block. The active version (`vcsVersion`, 1.16.5) is compiled in place: the shared text must stay in its state, which `Refresh active project` checks (nothing must change in `git status`). The other versions are compiled from `versions/<v>/build/generated/stonecutter/`. Run this task from PowerShell: from Git Bash, its name with spaces gives a `cmd` quoting error.

- **Stonecutter 0.10 requires a JVM 25 to run Gradle** ("Dependency requires at least JVM runtime version 25"). `platform/gradle/gradle-daemon-jvm.properties` sets `toolchainVersion=25`; the root build stays on JVM 21.
- **Ornithe is not another loader.** For 1.8.9, the build uses Loom 1.17.21 (the same pin as the root), the Ploceus 1.17.9 plugin (the release line aligned with Loom 1.17; the 1.18 line requires a Loom 1.18), `setIntermediaryGeneration(2)` and the `feather-gen2` mappings. The loader is Fabric Loader 0.20.1, whose classes are Java 8 bytecode. "No Fabric under 1.8.9" only holds for Fabric API.
- **Mixin is 0.8.7 everywhere**, shipped by the loader (`sponge-mixin 0.17.5+mixin.0.8.7`), 1.8.9 included; the brief said 0.8.5. MixinExtras 0.5.5 is loaded too.
- 1.8.9 runs under LWJGL `2.9.4+legacyfabric`. Under Windows, the smoke test opens a real GL window, on a dedicated desktop (see below); xvfb belongs to P3d.
- **The smoke test runs on a dedicated Windows desktop** (`CreateDesktop`, processes in a Job object, killed together). Measured on 1.20.4 and 1.21.11 launched on the current desktop, window behind another application: the menu only arrives after a click on the game window (3 min 39 s and 6 min 14 s of waiting). The render thread runs (`glfwWaitEventsTimeout`), all other threads are idle, and no Minecraft code on this path reads the focus. No effect: lifting the process's power throttling, posting `WM_MOUSEMOVE`; Windows refuses `SetForegroundWindow` and `SwitchToThisWindow` when another application has the foreground. The exact cause is not established; the workaround is measured (1.20.4: 17 s on the dedicated desktop). 1.8.9, 1.16.1 and 1.16.5 do not see it: their title screen is created before the first resource reload, that of 1.20.4 and 1.21.11 after.
- **Stopping the game: `Minecraft.getInstance().stop()`, not `Runtime.halt`.** With `halt(0)`, 1.20.4 and 1.21.11 (LWJGL 3) exit with `0xC0000409` (native emergency stop) even though the menu is reached. `stop()` exists under the same name in the five versions (Feather: `stop()` sets `running=false`, the loop then calls `shutdown()`). The cause of the `0xC0000409` is not analysed.
- **The Ornithe Maven publishes no `raven`, `sparrow` or `nests` for 1.8.9** (`maven-metadata.xml`: no 1.8.9 version). They are not declared. OSL is not declared either: the smoke test does not need it; to be added with the first module that depends on it.
- **Menu class under Feather: `net.minecraft.client.gui.screen.menu.TitleScreen#init`** (and not `gui.screen.TitleScreen`).
- **`downloadAssets` runs on 1 thread for 1.8.9**: the 1.8 asset index contains duplicate hashes, and Loom 1.17.21 deletes the same `.lock` twice in parallel (`NoSuchFileException`, reproduced twice). The other versions do not need it.
- The "Realms module missing" in the 1.8.9 log is the normal behaviour of `RealmsRemover` (Ploceus), not a crash.

## Pins

### Toolchain jars, checked by `verifyPins`

Each value is also the one in the `.sha256` file published next to the jar. The detail is in `platform/versions/<mc>/pins.sha256`.

| Coordinate | SHA-256 |
|---|---|
| `net.fabricmc:fabric-loader:0.20.1` | `d0c5a082e07410aaff9de7ab196aa6b4236002870f9ba3ad5c1260fcce5110ad` |
| `net.fabricmc:intermediary:1.16.1:v2` | `1daffb2da1503d79ab3f9ea3cf258ec5045cc41204d2a1151321e26652f3c654` |
| `net.fabricmc:intermediary:1.16.5:v2` | `d2e35bbd6aa35c2fe0880e064ea428cb7e2355010903ebad67e4048348bc25a0` |
| `net.fabricmc:intermediary:1.20.4:v2` | `c2df2c16cfdbf291a748aa937c80e79dc74cf7a3ef6266891d370a0e1f03cc4f` |
| `net.fabricmc:intermediary:1.21.11:v2` | `f45b9530d0becae596fd48743e3ee1733cc2cdc69128cdb7d8d3571de163ab87` |
| `net.ornithemc:feather-gen2:1.8.9+build.2:v2` | `e64635f25a8bed6633690528ebe346a01ceb7c40a38d6d782a36726150e2e030` |
| `net.ornithemc:calamus-intermediary-gen2:1.8.9:v2` | `45552a6227c40bbd172c2b33c2130365c0c155baaef906a19e4ad313fdc88a25` |

`verifyPins` fails on a different hash and on a list of coordinates that is not the file's (tried: wrong hash, missing line; a BOM is tolerated). It detects a republished or tampered jar. It does not protect against a Maven purge: a cold build then fails.

### Build plugins, checked by the gate

These jars are resolved by `pluginManagement` and do not go through `verifyPins`. Their hashes are here and in `platform/plugins.sha256`; the `plugins` cell of the matrix gate compares them with those of the Gradle cache before any Gradle call of the gate. The build itself does not check them.

| Plugin | Source used by the build | SHA-256 |
|---|---|---|
| Stonecutter `dev.kikugie:stonecutter:0.10` | Gradle portal (`plugins-artifacts.gradle.org`, hash-addressed path, 7,495,231 bytes) | `5f03f42ae3d519cdcd73268a75ee99b49105a540cfaa3c23bee3e4dae838fb3e` |
| Loom `net.fabricmc:fabric-loom:1.17.21` | Fabric Maven | `89c08938d865621172e3fb31036081399b2731a4971f599b42724b2509ff5b64` |
| Ploceus `net.ornithemc:ploceus:1.17.9` | Ornithe Maven | `04ece99cb468571d2f053fb6e3bffed56abc2661c33a0654358e6356a34cb863` |
| foojay `org.gradle.toolchains:foojay-resolver:1.0.0` | Gradle portal | `78b86a47dfdf7697c9bd15da78983fd80da7247d6e02fc106bdf07e0388b60a8` |

**Stonecutter 0.10 exists as two different jars.** Kikugie's Maven serves `f2c08076f7cade607ffd80ced18b174ce0ba99a06c8445df7302a117f6307ae6` (7,511,042 bytes). Between the two: 115 classes have a different CRC, 13 exist only in the portal's copy, 22 only in Kikugie's Maven copy (the antlr-kotlin packaging differs). One of the two was republished under the same version number. The build takes the portal's copy, because `gradlePluginPortal()` comes before Kikugie's Maven in `pluginManagement.repositories` and the portal is immutable (hash-addressed path). Changing the repository order would change the jar without changing the version: do not do it without updating the pin.

## Open conditions carried over

- Sodium stays blocked at 0.9.1, the `sodium094` variant is not done, Xray's fluid rendering is not restored. None of this touches `platform/`.
- Baritone and Iris are `compileOnly` in `main` (root); their per-version isolation is outside P3a.
- The root gate compiles with `--release 21` and does not see the Java 17 level (76 `case <Type> <name>` in 11 files, `getFirst`/`getLast`/`reversed`). In `platform/`, each version compiles with its own `--release`, so this gap does not exist there for the code of `platform/`.
- The root gate is still the P2 one (`scripts/gate.ps1`); the matrix gate replays it in its 26.2 column. Neither is hooked to a CI: there is none in this repository for `platform/`.

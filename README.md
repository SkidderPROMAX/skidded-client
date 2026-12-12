<p align="center">
<img src="src/main/resources/assets/meteor-client/icon.png" alt="Skidded Client logo" width="15%"/>
</p>

<h1 align="center">Skidded Client</h1>
<p align="center">A multi-version Minecraft utility client for Fabric, forked from <a href="https://github.com/femboypuppy/ember-client">Ember Client</a>, itself a fork of <a href="https://github.com/MeteorDevelopment/meteor-client">Meteor Client</a>.</p>

> **Work in progress.** The 26.2 client is the Meteor-based mod under a new name. The multi-version build in `platform/` compiles and starts on five Minecraft versions, but none of its modules has been run in a world yet (see [Status](#status)). Use it on single-player worlds, on your own server, or where the server rules allow it: several modules give an advantage over other players.

## Repository layout

| Path | What it is |
|---|---|
| `src/`, root Gradle build | The client for Minecraft **26.2** (Meteor Client code base, Fabric, Mojang mappings). |
| `platform/` | A separate Gradle + [Stonecutter](https://stonecutter.kikugie.dev) build for **1.21.11** (reference), **1.20.4**, **1.16.5**, **1.16.1** and **1.8.9**: one shared, Java 8 strict core (`skidded.core`, no Minecraft import), one host and one 2D renderer per version family, one jar per version. |
| `launcher/` | A small Python/tkinter launcher (offline accounts, Fabric, the client jar). Only useful on servers that accept offline accounts. |
| `tools/cosmetics/` | Offline converter from FBX / GLB / glTF animations to the JSON animation format of the Cosmetics module (Python standard library; Blender is needed for FBX). |
| `scripts/` | Build gates and smoke tests (Windows PowerShell). |
| `docs/` | Design notes, gate baselines and the version matrix. **Most of it is written in French for now.** |

## Supported versions

| Minecraft | Build | Mappings | Render engine |
|---|---|---|---|
| 26.2 | root | Mojang | Meteor's own |
| 1.21.11 (reference) | `platform/` | Mojang | `GuiGraphics` |
| 1.20.4 | `platform/` | Mojang | `GuiGraphics` |
| 1.16.5, 1.16.1 | `platform/` | Mojang | `PoseStack` |
| 1.8.9 | `platform/` | Feather gen2 (Ornithe) | fixed-function OpenGL |

The games of the matrix run on Java 21, 17, 8, 8 and 8 respectively. Pins for every version: [docs/compat-matrix.md](docs/compat-matrix.md) and [docs/p3-matrix.md](docs/p3-matrix.md). The Fabric Loader floor is 0.20.1.

Sodium, Baritone and ViaFabricPlus are optional. Sodium and ViaFabricPlus compatibility code lives in separate source sets, and every third-party mixin config is `"required": false`. Baritone is still a `compileOnly` dependency of the 26.2 build (isolating it is pending).

## Modules in `platform/`

28 modules in four categories. Each declares the Minecraft range it supports; outside that range the module manager refuses it with a message instead of enabling it.

- **Speedrun** (6): SetSeed, StrongholdFinder, BastionLocator, PortalCalculator, PearlPhase, AutoReset
- **PvP** (11): LagCompensation, Reach, Velocity, AutoClicker, CritAura, HitSelect, WTap, STap, BlockHit, SwordBlock, AimAssist
- **Farm** (10): AutoFarm, AutoReplant, AutoTool, AutoEat, AutoFish, AutoBreed, AutoShear, ChestOrganizer, ShulkerUnload, XpFarmLoop
- **Cosmetics** (1): client-side cosmetics, foundation only (next section)

## Cosmetics module (lot 0; lots 1 to 7 follow)

Client-side only: no packet, no server mod. Lot 0 is the foundation and renders nothing yet:

- a typed config (`config.json` plus a generated `config.schema.json`, 158 settings), validated all-or-nothing with readable messages, with presets, hot reload and a toggle key (F9 by default);
- a geometry format (`skidded-geo/1`: bones, cubes, vanilla-style skin UVs), a flat mesh builder and an LRU mesh cache, with triangle, bone and texture budgets enforced when a file is parsed;
- a frozen 24-bone rig and a converter that retargets FBX / GLB / glTF animations onto it at 30 fps (`tools/cosmetics/convert.py`).

Planned next: model, rig, animations, cosmetic slots, auras and orbiters, hit and walk effects, skybox. Details: [platform/src/main/resources/skidded/cosmetics/README.md](platform/src/main/resources/skidded/cosmetics/README.md).

## Building

Install a JDK 25 (Temurin recommended) and point `JAVA_HOME` at it; see [CONTRIBUTING.md](CONTRIBUTING.md#toolchain).

```
./gradlew build                          # Minecraft 26.2, jar in build/libs/
./gradlew -p platform build              # the five versions of the matrix, jars in platform/versions/<version>/build/libs/
./gradlew -p platform :1.8.9:coreCheck   # the core test-suite, run under the JDK of that version
```

On Windows PowerShell:

```
scripts/smoke-matrix.ps1 -Version 1.8.9   # starts the game to the title screen on a dedicated desktop, then stops it
scripts/gate-matrix.ps1                   # every check of the matrix, one cell per (version, check)
```

To use a jar, put the one for your Minecraft version in the `mods` folder of a Fabric profile (Fabric Loader 0.20.1 or newer, plus the Fabric API for that version).

## Status

Checked by the gates:

- every version of the matrix compiles at its own bytecode level and passes its toolchain pin checks;
- the core test-suite (3,311 checks) passes under JDK 8, 17 and 21;
- on each version the game reaches the title screen, every mixin target loads, the module manager enables every module in range, and a render probe draws the same pixels (628 text pixels, same hash) on all five versions.

**Not checked:** the behavior of any module in a world (the smoke tests stop at the title screen), the Cosmetics toggle key in a real game, Sodium 0.9.4 (the pin stays on 0.9.1) and ViaFabricPlus in a full play session. Opening the click GUI from the title screen crashes (inherited from Ember).

## Contributions

See [CONTRIBUTING.md](CONTRIBUTING.md) for the toolchain and the smoke test. Guidelines:

- Keep the build green: `scripts/gate-matrix.ps1` for `platform/`, `scripts/gate.ps1` for the 26.2 build.
- Keep every third-party mixin config `"required": false`.
- Do not move files in a commit that changes behavior.
- IDE or system-related files go in `.gitignore`, never in a pull request.
- Favour readability over compactness, and match the code that is already there.

Bugs and suggestions go in this repository's issue tracker.

## Credits

- [MeteorDevelopment](https://github.com/MeteorDevelopment/meteor-client) for Meteor Client, the code base this project forks, and [femboypuppy](https://github.com/femboypuppy/ember-client) for Ember Client.
- [Cabaletta](https://github.com/cabaletta) and [WagYourTail](https://github.com/wagyourtail) for [Baritone](https://github.com/cabaletta/baritone).
- The [Fabric](https://github.com/FabricMC) team, [Ornithe](https://ornithemc.net) for the 1.8.9 tooling, [Stonecutter](https://stonecutter.kikugie.dev), [Sodium](https://github.com/CaffeineMC/sodium) and [ViaFabricPlus](https://github.com/ViaVersion/ViaFabricPlus).

## License

[GNU General Public License v3.0](LICENSE). Skidded Client is a derivative of Meteor Client and keeps its original copyright headers. If you use any code from this repository, you must publish your modified source under the same license and state clearly that your application uses code from this project. The Meteor Client name, website, Discord server and donation page belong to the Meteor Development team, and this fork is not affiliated with them.

<p align="center">
<img src="src/main/resources/assets/meteor-client/icon.png" alt="Skidded Client logo" width="15%"/>
</p>

<h1 align="center">Skidded Client</h1>

Skidded Client is a multi-version Minecraft utility client for Fabric, forked from [Ember Client](https://github.com/femboypuppy/ember-client), itself a fork of [Meteor Client](https://github.com/MeteorDevelopment/meteor-client).
The 26.2 client is the Meteor-based mod under a new name; `platform/` builds a shared, Java 8 strict core for 1.21.11, 1.20.4, 1.16.5, 1.16.1 and 1.8.9.
A native Rust launcher installs and starts any of the six versions in an isolated instance.

> **Work in progress.** None of the modules in `platform/` has been run in a world yet (see [Status](#status)). Use it on single-player worlds, on your own server, or where the server rules allow it: several modules give an advantage over other players.

## Prerequisites

| Tool | Needed for | Notes |
|---|---|---|
| JDK 25 and Gradle | the client (root build and `platform/`) | Temurin recommended, `JAVA_HOME` pointing at it. Gradle is the wrapper (9.9.1): always use `./gradlew`. Older JDKs (8, 17, 21) used to compile and run each version are downloaded by Gradle (foojay resolver). See [CONTRIBUTING.md](CONTRIBUTING.md#toolchain). |
| Rust stable with cargo | the launcher in `launcher/` | The compiler is pinned in `launcher/rust-toolchain.toml` (1.100.1); `Cargo.lock` is committed. |
| Windows PowerShell 5.1 | `scripts/` | Smoke tests and gates. They run the game on a dedicated Windows desktop. |
| Python 3 | `tools/cosmetics/` only | Standard library only. Blender is needed to convert FBX files. Python is not involved in building or launching the client. |

## Build and run

```
./gradlew build                          # Minecraft 26.2, jar in build/libs/
./gradlew -p platform build              # 1.21.11, 1.20.4, 1.16.5, 1.16.1, 1.8.9; jars in platform/versions/<version>/build/libs/
./gradlew -p platform :1.8.9:coreCheck   # the core test-suite, run under the JDK of that version

scripts/smoke-matrix.ps1 -Version 1.8.9  # starts the game to the title screen on a dedicated desktop, then stops it
scripts/gate-matrix.ps1                  # every check of the matrix, one cell per (version, check)

cd launcher && cargo build --release     # launcher/target/release/skidded-launcher(.exe)
```

Start `skidded-launcher`, add an offline account, pick a version, press Install, then Play. The launcher takes the client jar from the build output when it runs from inside a checkout, or from `client-jars/<version>/` in its data folder; see [launcher/README.md](launcher/README.md). To install by hand instead, put the jar for your Minecraft version in the `mods` folder of a Fabric profile (Fabric Loader 0.20.1 or newer, plus the Fabric API for that version; Ornithe for 1.8.9).

## Controls

| Version | Open the menu | Change it |
|---|---|---|
| 26.2 | **Insert** (the click GUI; `.` opens the command bar) | Options > Controls > Key Binds > Skidded Client, or the "Menu key" row of Client Settings in the menu. It is a vanilla key mapping, saved in `options.txt` as `key_key.meteor-client.open-gui`. |
| 1.21.11 to 1.8.9 (`platform/`) | **Right Shift** (the click GUI: left click turns a module on or off, right click opens its settings, key and key mode; type to search) | A module key (F1 to F12 or Insert, toggle or hold) in the GUI or with `.bind <module> <key\|none> [hold]`. Profiles: the Profiles section of the GUI or `.profile save\|load\|delete <name>`. The chat commands `.modules`, `.toggle <module>` and `.set <key> <value>` still work. The Cosmetics toggle key (F9 by default) is `toggle_key` in `cosmetics/config.json`. |

## Discord Rich Presence

Shows "Playing Skidded Client" on Discord with the Minecraft version, where the player is (menus, Overworld, Nether, End) and the elapsed time. It talks to the Discord desktop client of the same machine through its local IPC (`\\.\pipe\discord-ipc-N` on Windows, the `discord-ipc-N` socket elsewhere); nothing goes through the network. Off by default, since it tells your Discord friends what you are doing.

| Version | Turn it on | Application ID setting |
|---|---|---|
| 26.2 | Misc > Discord Presence in the click GUI | `application-id` |
| 1.21.11 to 1.8.9 | `.toggle DiscordPresence` | `.set discordpresence.app_id <id>` |

The name and logo Discord shows come from the "Skidded Client" Discord application (ID `1581603648566468640`, logo under Rich Presence > Art Assets with the key `skidded`). It is the default, so the module works without setup; a fork can set its own Application ID in the module settings. On 1.8.9 and 1.16.x (Java 8), Linux and macOS are not supported: Unix sockets need Java 16 or newer.

## Repository layout

| Path | What it is |
|---|---|
| `src/` | The 26.2 client (Meteor Client code base, Fabric, Mojang mappings): `src/main`, the Fabric client gametest in `src/gametest`, and the Java 8 entry class of the jar in `src/launcher`. Built by the root Gradle build. |
| `platform/` | A separate Gradle + [Stonecutter](https://stonecutter.kikugie.dev) build for the other five versions. `platform/src/main/java/skidded/platform` is the shared platform code, `platform/versions/<version>/` holds what differs per version (host, mixins, 2D renderer, toolchain pins), `platform/src/coreCheck` is the core test-suite. |
| `platform/src/main/java/skidded/core` | **skidded.core**: modules, config, events, math, geometry and the Cosmetics foundation. Java 8 strict, no Minecraft import: it compiles alone with `--release 8` and is the same text for every version. |
| `launcher/` | The launcher, a standalone Rust crate (egui, tokio, reqwest on rustls). Not part of the Gradle build. |
| `tools/cosmetics/` | Offline converter from FBX / GLB / glTF animations to the JSON animation format of the Cosmetics module (Python). |
| `scripts/` | Smoke tests and gates for the client builds (Windows PowerShell). |
| `docs/` | Design notes, gate baselines, the version matrix, the optimization-mod matrix and the version audit. |
| `build-logic/` | Gradle convention plugin of the root build (`skidded.conventions`, version helpers). |
| `gradle/` | Version catalog, toolchain pins (`pins.sha256`) and the wrapper. |
| `compat/` | Third-party compatibility code compiled in separate source sets (Sodium, ViaFabricPlus) and `mods.json`, the one list of mods the launcher installs and Gradle pins. |
| `.github/` | Issue templates, the inherited Meteor workflows (they trigger on `master` only and need secrets this fork does not have) and the launcher workflow. |

## Supported versions

| Minecraft | Build | Mappings | Render engine | Game JDK | Verified |
|---|---|---|---|---|---|
| 26.2 | root | Mojang | Meteor's own | 25 | built; smoke green (title screen, world, GUI; also with Sodium and with Sodium + ViaFabricPlus; GUI from the title screen checked without third-party mods only) |
| 1.21.11 (reference) | `platform/` | Mojang | `GuiGraphics` | 21 | built; smoke green to the title screen; `coreCheck` 3367 checks |
| 1.20.4 | `platform/` | Mojang | `GuiGraphics` | 17 | built; smoke green to the title screen; `coreCheck` 3367 checks |
| 1.16.5 | `platform/` | Mojang | `PoseStack` | 8 | built; smoke green to the title screen; `coreCheck` 3367 checks |
| 1.16.1 | `platform/` | Mojang | `PoseStack` | 8 | built; smoke green to the title screen; `coreCheck` 3367 checks |
| 1.8.9 | `platform/` | Feather gen2 (Ornithe) | fixed-function OpenGL | 8 | built; smoke green to the title screen; `coreCheck` 3367 checks |

Toolchain pins for every version: [docs/compat-matrix.md](docs/compat-matrix.md) and [docs/p3-matrix.md](docs/p3-matrix.md). Comparison with LiquidBounce and per-version wiring: [docs/version-audit.md](docs/version-audit.md). The Fabric Loader floor is 0.20.1.

Sodium, Baritone and ViaFabricPlus are optional. Sodium and ViaFabricPlus compatibility code lives in separate source sets, and every third-party mixin config is `"required": false`. Baritone is still a `compileOnly` dependency of the 26.2 build (isolating it is pending). Optimization mods (Lithium, FerriteCore, ImmediatelyFast) are listed per version in `compat/mods.json`, pinned and hashed; see the optimization section of [docs/compat-matrix.md](docs/compat-matrix.md).

## Modules in `platform/`

29 modules in five categories. Each declares the Minecraft range it supports; outside that range the module manager refuses it with a message instead of enabling it.

- **Speedrun** (6): SetSeed, StrongholdFinder, BastionLocator, PortalCalculator, PearlPhase, AutoReset
- **PvP** (11): LagCompensation, Reach, Velocity, AutoClicker, CritAura, HitSelect, WTap, STap, BlockHit, SwordBlock, AimAssist
- **Farm** (10): AutoFarm, AutoReplant, AutoTool, AutoEat, AutoFish, AutoBreed, AutoShear, ChestOrganizer, ShulkerUnload, XpFarmLoop
- **Cosmetics** (1): client-side cosmetics, foundation only (next section)
- **Misc** (1): DiscordPresence (see Discord Rich Presence below)

## Cosmetics module (lots 0 and 1; lots 2 to 7 follow)

Client-side only: no packet, no server mod, other players still see the normal skin.

- Lot 1: your player is a 3D avatar (`steve_grotesque_hd`, classic and slim arms) wearing your own skin, with seven original emotes (wave, cheer, clap, headbang, robot, shuffle, bow). On 1.21.11 to 1.8.9: the Cosmetics module, `.emote <name>`. On 26.2: menu (Insert) > Cosmetics > Custom Model, with one button per emote and an emote key; the same model files and `skidded.core.cosmetics` code are compiled into the 26.2 jar.

Lot 0 is the foundation:

- a typed config (`config.json` plus a generated `config.schema.json`, 158 settings), validated all-or-nothing with readable messages, with presets, hot reload and a toggle key (F9 by default);
- a geometry format (`skidded-geo/1`: bones, cubes, vanilla-style skin UVs), a flat mesh builder and an LRU mesh cache, with triangle, bone and texture budgets enforced when a file is parsed;
- a frozen 24-bone rig and a converter that retargets FBX / GLB / glTF animations onto it at 30 fps (`tools/cosmetics/convert.py`).

Planned next: model, rig, animations, cosmetic slots, auras and orbiters, hit and walk effects, skybox. Details: [platform/src/main/resources/skidded/cosmetics/README.md](platform/src/main/resources/skidded/cosmetics/README.md).

## Status

Checked by the gates:

- `scripts/gate-matrix.ps1` (2026-12-12): green on every cell for the five `platform/` versions (pins, core, build, class baseline, smoke, mixin and module lines) and for the 26.2 root cell (build, smoke with no mod, with Sodium and with Sodium + ViaFabricPlus, 1,393-class baseline, source fingerprint).
- One render line, identical on the six versions: `rect=ok text-pixels=628 text-hash=a89a9ea4296f09b`.
- `./gradlew build`, `./gradlew -p platform build` and `coreCheck` under JDK 21, 17 and 8.
- Lithium, FerriteCore and ImmediatelyFast (where a build exists): smoke green on 1.21.11, 1.20.4 and 1.16.5 with the same render hash. Sodium on top of them: green on the same three versions (0.8.15, 0.5.8, 0.2.0).
- Launcher: `cargo fmt --check`, `cargo clippy -- -D warnings` and 45 tests pass; real installs and starts of the six versions reached the title screen (1.16.1 also with LazyDFU).
- Click GUI: drawn in a flat creative world and captured on the five `platform/` versions (development `WorldShot` run), with modules switched on and settings opened; `coreCheck` covers its clicks, sliders, keys, hold mode, search, text settings and profiles.

**Not checked:** the behavior of any module in a world (the smoke tests of `platform/` stop at the title screen), the Cosmetics toggle key in a real game, Sodium 0.9.4 on 26.2 (the pin stays on 0.9.1), Lithium, FerriteCore and ImmediatelyFast on 26.2 (hashed, not run), ViaFabricPlus in a full play session, the Rust CI workflow (never run), a real install of the Windows .msi of the launcher (it was built and unpacked only), and the other installers (`cargo bundle`, `cargo deb`, AppImage) and its installs of versions other than 1.8.9 and 26.2.

## Contributions

See [CONTRIBUTING.md](CONTRIBUTING.md) for the toolchain and the smoke test. Guidelines:

- Keep the build green: `scripts/gate-matrix.ps1` for `platform/`, `scripts/gate.ps1` for the 26.2 build, `cargo fmt --check`, `cargo clippy -- -D warnings` and `cargo test` in `launcher/`.
- Keep every third-party mixin config `"required": false`.
- Do not move files in a commit that changes behavior.
- IDE or system-related files go in `.gitignore`, never in a pull request.
- Favour readability over compactness, and match the code that is already there.
- The language of the repository is English: documentation, comments, log and exception messages, commit messages.

Bugs and suggestions go in this repository's issue tracker.

## License and credits

[GNU General Public License v3.0](LICENSE). Skidded Client is a derivative of Meteor Client and keeps its original copyright headers. If you use any code from this repository, you must publish your modified source under the same license and state clearly that your application uses code from this project. The Meteor Client name, website, Discord server and donation page belong to the Meteor Development team, and this fork is not affiliated with them.

Third-party mods are only bundled or installed by the launcher when their license is compatible with the GPL-3.0; licenses are recorded per mod in `compat/mods.json`. Sodium is the exception: its recent builds are under PolyForm Shield 1.0.0, so this project never redistributes it; with the Optimization mods switch on, the launcher downloads it from Modrinth's own CDN (SHA-512 checked), like the other mods. Sodium exists for 26.2, 1.21.11, 1.20.4 and 1.16.5, not for 1.16.1 or 1.8.9. 1.16.1 gets LazyDFU (MIT) instead. 1.8.9 has none: the Ornithe optimization mods tried (Argentum, OSL with Lomka) need Java 25 or a newer logging stack and crash the Java 8 instance at start.

- [MeteorDevelopment](https://github.com/MeteorDevelopment/meteor-client) for Meteor Client, the code base this project forks, and [femboypuppy](https://github.com/femboypuppy/ember-client) for Ember Client.
- [Cabaletta](https://github.com/cabaletta) and [WagYourTail](https://github.com/wagyourtail) for [Baritone](https://github.com/cabaletta/baritone).
- The [Fabric](https://github.com/FabricMC) team, [Ornithe](https://ornithemc.net) for the 1.8.9 tooling, [Stonecutter](https://stonecutter.kikugie.dev), [Sodium](https://github.com/CaffeineMC/sodium), [Lithium](https://github.com/CaffeineMC/lithium), [FerriteCore](https://github.com/malte0811/FerriteCore), [ImmediatelyFast](https://github.com/RaphiMC/ImmediatelyFast) and [ViaFabricPlus](https://github.com/ViaVersion/ViaFabricPlus).
- [Eclipse Temurin](https://adoptium.net) (the launcher downloads its JREs), [egui](https://github.com/emilk/egui), and the Rajdhani font (SIL OFL, `launcher/assets/OFL.txt`).

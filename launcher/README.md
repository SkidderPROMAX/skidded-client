# Skidded Launcher

Native launcher for Skidded Client, written in Rust (egui through eframe, tokio, reqwest on rustls). No Python, no Java, no webview and no Node in the launch path: the game is started as an external process. The launcher sits outside the Gradle build.

## What it does

- Version selector limited to the supported matrix (26.2, 1.21.11, 1.20.4, 1.16.5, 1.16.1, 1.8.9), showing the render engine and the expected JDK of each.
- Offline players (name and a stable UUID, the one an offline-mode server computes; no password, no token). A corrupt `accounts.json` or `settings.json` is kept as `<name>.corrupt` instead of being overwritten.
- One isolated instance per version under the launcher data folder: vanilla client from the Mojang manifest (SHA-1 checked), libraries, assets and natives, plus the loader profile (Fabric for modern versions, Ornithe for 1.8.9).
- Mods copied into the instance `game/mods` folder: the client jar of the version, the Fabric API (when one exists for that version) and the optimization mods, read from `compat/mods.json` (single source, hashed). Game jars are never modified.
- Java: a local runtime of the exact major is reused; otherwise a Temurin JRE comes from the Adoptium API and is cached. Majors: 8 for 1.8.9 and 1.16.x, 17 for 1.20.4, 21 for 1.21.11, 25 for 26.2 (the Mojang profile wins if it disagrees).
- Four pages on a navigation rail. Home: a drawn backdrop (no image file), the player, a version picker, one big button (Install, Repair or Play, with its progress, plus Check files and Cancel), what is new, memory and optimization mods, and the versions at a glance. Versions: one card per version (era, loader, Java, state). Settings: players, memory, optimization mods, folders. Console: downloads with bytes and rate, and a filterable log (All, Warnings, Errors) with Copy and Open folder. An error dialog. Settings are saved as soon as they change.
- The started game is watched: Play stays disabled while it runs, and an exit with an error code opens a dialog that names the game log.
- No telemetry. The only network calls are the ones an install needs: Mojang, the loader metadata service, Adoptium, the Mojang asset and library hosts, and the CDN URLs listed in `compat/mods.json`.

## Where things are

Data folder (resolved by the `directories` crate): `%APPDATA%\SkidderPROMAX\Skidded Launcher\data` on Windows, `~/.local/share/skidded-launcher` style paths elsewhere. `--data-dir <path>` overrides it.

```
accounts.json  settings.json  mods.json (optional override of compat/mods.json)
logs/launcher.<date>                       launcher-wide log, rotated daily, 7 files kept
runtime/temurin-<major>/                   downloaded JREs
client-jars/<version>/*.jar                drop-in folder for client jars
instances/<version>/
    instance.json  versions/  libraries/  assets/  natives/
    game/ (working directory, mods/)
    logs/launcher.<date>                   this instance's install and launch log, rotated daily
    logs/game.log, game.previous.log       output of the game process
```

The client jar is taken, in this order, from `client-jars/<version>/`, from the build output of a checkout, and otherwise downloaded from the GitHub release named in `compat/mods.json` (role `client`, SHA-512 checked). To run your own build, let the launcher find the build output (when the launcher binary lives inside a checkout, it looks in `build/libs` for 26.2 and `platform/versions/<version>/build/libs` for the others) or copy the jar to `client-jars/<version>/`.

## Prerequisites

- Rust stable with cargo. The compiler is pinned in `rust-toolchain.toml` (1.100.1); `rust-version` in `Cargo.toml` is set to 1.100. The pin is the Rust-side equivalent of `verifyPins`: `Cargo.lock` is committed and CI builds with `--locked`.
- Windows: the MSVC build tools, or any toolchain rustc can link with (`x86_64-pc-windows-gnullvm` with llvm-mingw works). Linux: the usual egui system libraries (`libxkbcommon`, `libwayland`, `libgl`).
- A C compiler is needed by `ring` (rustls crypto) and `embed-resource` on Windows.

## Commands

```
cargo build --release          # target/release/skidded-launcher(.exe), LTO and stripped
cargo test                     # 45 unit tests: download resume and hashes, rules, profile merge, launch command, accounts, settings, engine guards, JRE unpack, fonts
cargo fmt --check
cargo clippy --all-targets -- -D warnings

# developer modes without a window
skidded-launcher --install 1.8.9
skidded-launcher --launch 1.8.9 Steve_1
skidded-launcher --demo --screenshot out.png     # UI check with fake progress
```

## Packaging

Name, version and icon come from `Cargo.toml` and `assets/`.

```
cargo install cargo-bundle && cargo bundle --release       # macOS .app, Linux .deb layout
cargo install cargo-deb    && cargo deb                    # .deb (uses packaging/skidded-launcher.desktop)
cargo wix --nocapture                                      # Windows .msi from wix/main.wxs (needs the WiX Toolset 3.x, WIX set)
packaging/appimage.sh                                      # AppImage through linuxdeploy
```

The Windows .msi is the only path that has been run: `RUSTFLAGS="--remap-path-prefix=<your home folder>=/build" cargo build --release --locked` (so the binary does not embed local paths), then `cargo wix --no-build --nocapture` with WiX 3.14 and cargo-wix 0.3.9, which gave `skidded-launcher-1.0.4-x64.msi` (per-machine install under Program Files, a Start menu shortcut, no PATH change). The package was checked by extracting it with `msiexec /a`; a real install, upgrade and uninstall have not been tried. The `.app`, `.deb` and AppImage paths have not been run.

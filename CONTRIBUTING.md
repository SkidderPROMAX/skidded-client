# Contributing

Pull request guidelines are in the [README](README.md#contributions). This file covers the build environment.

## Toolchain

- **JDK 25** (Temurin recommended), with `JAVA_HOME` pointing at it. The 26.2 build compiles with a Java 25 toolchain. If no local JDK 25 is found, Gradle downloads one through the foojay resolver (`settings.gradle.kts`), so the first build may take longer.
- **Gradle 9.9.1, through the wrapper.** Always use `./gradlew` (`gradlew.bat` on Windows), never a system Gradle. The wrapper downloads Gradle itself.
- **Run Gradle on JDK 25 too.** The current build also launches on JDK 21, but the planned Stonecutter 0.10 migration needs JDK 25 to start Gradle, so contributors should not rely on 21.

`./gradlew --version` shows which JVM launches Gradle (the `Launcher JVM` line).

## Building

```
./gradlew build
```

The jar is written to `build/libs/`. Dependency pins for each Minecraft version are in [docs/compat-matrix.md](docs/compat-matrix.md).

## Smoke test

`scripts/smoke.ps1` (Windows PowerShell) launches the client in a Fabric client gametest (`src/gametest`): title screen, which Path Manager is active (`none` without Baritone, `Baritone` with it, and then that the Baritone mixin was applied), a world on a local dedicated server, the click GUI opened by its keybind, then an audit of `latest.log` for mixin failures of this mod. The log, screenshots and any crash report go to `build/smoke/<name>`; exit code 0 means green.

- `scripts/smoke.ps1`: no third-party mods.
- `scripts/smoke.ps1 -Sodium`: with Sodium.
- `scripts/smoke.ps1 -SodiumVersion mc26.2-0.9.4-fabric`: another Sodium at runtime only; the code is still compiled against the catalog pin. For checking what a Sodium bump does to a jar built before it.
- `scripts/smoke.ps1 -Sodium -Vfp`: with Sodium and ViaFabricPlus. The world step is skipped in this mode, because ViaFabricPlus breaks the in-process server of the gametest (`via-encoder`); it checks startup and the ViaFabricPlus mixin bridge instead.
- `scripts/smoke.ps1 -Baritone`: with Baritone. The world step is skipped too: Baritone starts a non-daemon thread pool when a world is joined, and the gametest's shutdown watchdog then crashes the JVM (exit value -8).

On other systems run `./gradlew runClientGameTest` directly (`-Psmoke.sodium[=<version>]`, `-Psmoke.vfp`, `-Psmoke.baritone` add the mods). If the game crashes, Fabric opens a dialog that keeps the JVM alive: close it by hand.

Known issue inherited from Ember: opening the click GUI from the title screen crashes (`EmberClickGui.buildPanels`, an `ItemStack` is created before the components are bound), so the test opens it in game.

## Mixins

Every mixin config for a third-party mod (Baritone, Sodium, Lithium, Indigo, ViaFabricPlus) must stay `"required": false`. Why: [docs/compat-matrix.md](docs/compat-matrix.md#mixins--les-configs-de-mods-tiers-restent-requiredfalse).

# P2 gate

Decision, procedure and starting measurement. The script is `scripts/gate.ps1`.

## Decision

The rule "green build on 26.2 and on 1.21.11 at every commit" is suspended for P2: the 1.21.11 subproject does not exist before P3, so there is nothing to build. It is replaced, for each P2 commit, by four conditions:

1. the 26.2 build is green (`./gradlew build`, which includes `verifyPins`);
2. the smoke test is green (`scripts/smoke.ps1`, no third-party mod);
3. the fingerprint of the shared code's compilation errors against 1.21.11 is at most equal to the baseline below, and contains no new category: each (diagnostic, symbol) pair may go down but not up. A plain total could hide a swap, one error fixed and another introduced;
4. the class list of the 26.2 jar is unchanged.

Stop criterion: a commit that raises the 1.21.11 errors gets its fix before the next domain.

Budget: if P2 goes past about 15 commits without P3 having started, we stop and P3 goes first.

Count (`git rev-list --count pre-p2..HEAD`): 15 at the commit that replaces `_`, of which 9 before the baseline (the mandatory fixes, the smoke harness, the gate) and 6 for domains (Sodium shim, VFP bridge, three launcher commits, `_`). The budget is reached: P2 stops there and the next commit belongs to P3. Replacing `_` is a single cross-cutting commit rather than one per domain, to stay within this budget; its breakdown is in its message. Left out of P2: isolating Baritone and Iris behind an interface, and the Java 17 level of the shared code (see the limits).

Unchanged: never break 26.2 or 1.21.11 to get an older version to pass.

## Running the gate

```
scripts/gate.ps1                      # the four steps
scripts/gate.ps1 -Only fingerprint    # one step (build, smoke, fingerprint, classes)
scripts/gate.ps1 -SmokeWith Sodium,Sodium+Vfp   # bare smoke, then once per variant (third-party mods at runtime: Sodium, Vfp, Baritone, combinable with +)
```

Exit code 0 if green. The steps take about 10 s (warm build), 35 s to 2 min (smoke), 10 s (fingerprint, once Loom is cached), under 1 s (classes). The first fingerprint downloads Minecraft 1.21.11 and its mappings.

- **Fingerprint.** `scripts/gate.ps1` copies `src/main/java` into a scratch copy (by default `build/gate/1.21.11`, option `-Work`), with the version catalog rewritten by `scripts/gate/1.21.11/overlay.properties` and `scripts/gate/1.21.11/build.gradle.kts` as dependencies. Gradle (Loom, remap mode, Mojang mappings) only builds the compilation classpath; `javac` is then run directly, with `--release 21 -XDrawDiagnostics -XDshould-stop.ifError=FLOW -Xmaxerrs 1000000 -proc:none`. A fingerprint is the diagnostic key plus its arguments, without file, line or location: moving a file does not change it. Diagnostics without arguments (for example `method.does.not.override.superclass`) are counted without detail.
- **Classes.** The `.class` entries of the jar are compared, name for name, with `docs/p2-gate/classes-26.2.txt`. A commit that adds or renames classes on purpose (the Sodium shim adds some) passes `-AcceptClasses` and writes the delta in its message.
- **Re-baseline.** `-WriteBaseline` rewrites `docs/p2-gate/fingerprint-1.21.11.txt`. Use it only if a commit legitimately reveals errors that were masked until then (javac does not reach everything at once), with the justification in the commit message. A decrease is not re-baselined: a commit that fixes errors rewrites the file in the same commit.

## Starting measurement

Measured on `649da3af8` (shared code identical to the 26.2 code), in a scratch copy of the gate (`gate-1.21.11\`, local path removed).

| Item | Value |
|---|---|
| Minecraft, mappings | 1.21.11, official Mojang mappings (Loom 1.17.21, `net.fabricmc.fabric-loom-remap`) |
| JDK | Temurin 21.0.13, target `--release 21` |
| Fabric API | 0.141.7+1.21.11 (modules `fabric-api-base`, `fabric-resource-loader-v1`, `fabric-renderer-indigo`) |
| Sodium, Lithium, Iris | `mc1.21.11-0.8.15-fabric`, `mc1.21.11-0.21.4-fabric`, `1.10.8+1.21.11-fabric` |
| ModMenu | 17.0.1 (release; the matrix said "beta only", but 17.0.0 and 17.0.1 are releases) |
| Baritone | `1.21.11-20260103.131549-1`, SHA-256 `3e8c7ab86b7c0148f8711ca2e7cb608712dbc2a97253de0f131ec3db41a2bd3c` (identical to the `.sha256` on the Meteor Maven) |
| ViaFabricPlus | 4.4.15 |
| Only adaptation of a source file | header of `meteor-client.classtweaker`: `official` becomes `named` |

**1,235 errors, 226 distinct fingerprints, in 322 of the 980 files.** The other 658 compile without errors against 1.21.11 in this state.

### By category

| Diagnostic | Errors | Fingerprints | Meaning |
|---|---|---|---|
| `cant.resolve.location` | 620 | 81 | class or variable not found |
| `cant.resolve.location.args` | 345 | 89 | method not found |
| `preview.feature.disabled.plural` | 144 | 1 | anonymous variable `_`, Java 22; preview in 21 |
| `doesnt.exist` | 58 | 17 | package missing |
| `cant.apply.symbol` | 22 | 14 | method present, different signature |
| `method.does.not.override.superclass` | 20 | 1 | `@Override` without a parent method |
| `cant.resolve` | 14 | 13 | symbol not found, no location |
| others (`is.preview`, `cant.apply.symbols`, `prob.found.req`, `does.not.override.abstract`, `cant.deref`, `not.within.bounds`) | 12 | 10 | |

### By domain

| Domain (`meteordevelopment/meteorclient/...`) | Errors | Files in error / files |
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
| root (`MeteorClient`, `MixinPlugin`) | 8 | 1 / 2 |
| `mixininterface` | 4 | 2 / 21 |
| `systems/proxies`, `systems/macros` | 2 + 2 | 2 + 1 / 3 + 2 |
| `pathing`, `modintegration`, `systems`, `systems/config`, `systems/friends`, `systems/waypoints` | 1 each | 1 each |

The 14 extra errors in `systems/modules` are in one of the two `StashFinder.java` files (`donut` or `world`), which cannot be told apart by name alone in the raw diagnostic.

### What dominates

| Errors | Symbol | Reading |
|---|---|---|
| 144 | anonymous variable `_` | language, not API: replaced by a named variable in the 144 files (see the history) |
| 119 | `GuiGraphicsExtractor` | class absent in 1.21.11, which has `GuiGraphics` (checked on the remapped jar) |
| 110 | `EntityTypes` (variable) | absent in 1.21.11, not examined further |
| 110 | `Gui.screen()` | method absent in 1.21.11, where the current screen is the field `Minecraft.screen` (checked) |
| 32 | `BlockEntityTypes` (variable) | absent in 1.21.11, not examined further |
| 27 | `mainCamera` | absent in 1.21.11, not examined further |
| 22 | `levelExtractor` | absent in 1.21.11, not examined further |
| 20 | `@Override` without a parent | mixin or screen methods whose parent no longer exists |
| 16 | package `net.minecraft.client.renderer.state.level` | absent in 1.21.11 |

A notable share looks mechanical (anonymous variables, access to the current screen, the `GuiGraphics` rename) and would be settled by a small number of indirections rather than file by file. `renderer` and the rendering mixins are probably the real core of the divergence: to be confirmed file by file at extraction time.

## Limits of the measurement

- This is a **compilation** measurement. It says nothing about behaviour on 1.21.11 (mixins applied, rendering), which only P3 can test.
- javac may not reach all the errors at once: some only appear once others are fixed. `should-stop.ifError=FLOW` pushes attribution as far as possible, no further. Hence the re-baseline rule.
- Fingerprints without a symbol (20 `@Override`) do not tell two files apart: a swap between two of these errors would pass.
- The 1.21.11 pins are candidates, measured but not compiled by the build: Sodium 0.8.15 and the others are not checked by `verifyPins`.
- The Fabric API subset (3 modules) is the one from the 26.2 build; an API missing from these modules would be reported as an error, not as a missing dependency.
- The gate compiles with `--release 21`: it does not see what 1.20.1 (Java 17) will reject. The shared code still has 76 `case <Type> <name>` (type patterns in a `switch`, Java 21) in 11 files, and 49 lines that call `getFirst`, `getLast`, `removeFirst`, `removeLast` or `reversed`: some are Java 21 API (`SequencedCollection`), the rest are on `Deque` or `LinkedList`, which have had them for a long time. To be sorted out with the 1.20.1 subproject.

## Checks of the gate itself

Measured on the same scratch copy:

| Trial | Expected result | Result |
|---|---|---|
| added file that references a nonexistent class | red, new fingerprint | red: 1,238 errors against 1,235, 3 new fingerprints |
| `AirJump.java` (1 error) removed: `Modules.java` no longer finds the class | red even with an unchanged total | red: 1,235 against 1,235, but `+1 cant.resolve.location AirJump` |
| `AirJump.java` moved to another folder, same package | green | green: 1,235, 226 fingerprints |
| same tree rerun without `-WriteBaseline` | green | green, 0 fingerprints up |

The second trial is the case that matters for P2: moving a diverging file out of the shared code makes its errors disappear but makes appear those of everything that references it (here the registration in `Modules`). An extraction passes the gate only if those references also go through an indirection.

## 26.2 class list

`docs/p2-gate/classes-26.2.txt`: 1,393 classes in `skidded-client-26.2-local.jar` (1,574 entries, of which 13 nested jars), established on `649da3af8`.

## Baseline history

Each P2 commit that lowers the errors rewrites `fingerprint-1.21.11.txt` (`-WriteBaseline`): the decrease becomes the new ceiling.

| After | Errors | Fingerprints | Classes |
|---|---|---|---|
| initial measurement (`649da3af8`) | 1,235 | 226 | 1,393 |
| Sodium shim: the 9 mixins leave the shared code | 1,221 | 223 | 1,393 (9 renamed) |
| VFP bridge: `GeneralSettingsMixin` leaves the shared code | 1,215 | 218 | 1,393 (unchanged) |
| anonymous variable `_` replaced in 144 files | 1,071 | 217 | 1,393 (unchanged) |

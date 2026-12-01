# FasterThanLight NX — FTL: Faster Than Light on Nintendo Switch homebrew

<img src="switch/icon.jpg" alt="FasterThanLight NX icon" width="128" align="right">


Nintendo Switch 1 homebrew (NRO) port of [Project Wormhole](https://gitlab.com/znixian/xftl),
the clean-room reimplementation of the **FTL: Faster Than Light** engine by Campbell Suter (ZNix)
and contributors, built on top of the [Pocket Wormhole](https://github.com/adamkulik/pocket-wormhole)
Android port. The engine loads all game assets from your own `ftl.dat`.

**No FTL assets are included. You must own the game.** FTL: Faster Than Light is © Subset Games;
this project is not affiliated with or endorsed by them.

Version française : [README.fr.md](README.fr.md).

## Download

Each push to `main` builds the NRO on GitHub Actions ("Build NRO" workflow, artifact
`FasterThanLight-nx-<version>`); tagged versions are attached to the
[Releases](../../releases) page. The zip holds `switch/wormhole/FasterThanLight-nx.nro` and a short
install guide (`README.md`, French `LISEZMOI.md`): unzip it at the root of the SD card, copy your
own `ftl.dat` next to the NRO, and launch it in application mode (see
[Running on a Switch](#running-on-a-switch)). The project's internal codename is *Wormhole NX*.

## Status

| Phase | State |
|---|---|
| 0. Toolchain (devkitA64, libnx, mesa, openal-soft, libffi, Clearwing) | done |
| 1. "Hello Switch": Kotlin → Clearwing VM → C++ → NRO, GL 4.3 core context, touch/pad, sdmc I/O | done |
| 2. Engine extracted into a pure-JVM `engine/` module | done |
| 3. Runtime gaps (`java.nio.file`, `RandomAccessFile`, SAX parser...) + full transpile on desktop | done: scripted desktop run reaches the hangar, starts a run and fights a pirate (see docs/TESTPLAN.md) |
| 4. Switch platform layer (EGL/GL, OpenAL, touch + controller cursor, swkbd, romfs) | **runs on a real Switch 1 (Atmosphère, application mode): menu at 60 fps, hangar at 53 to 58 fps, in flight 39 to 48 fps since the texture atlases and the single draw stream (20 to 25 before), controller cursor and Save + Quit confirmed; left: a ~120 ms collection every ~20 s and half-second loads on beacon jumps, tracked with the `perf:` line in `log.txt`** |
| 5. Full playability, mods, `continue.sav` export/import | Save + Quit / CONTINUE confirmed on the Switch; mod loading (`order.txt`, `.ftl`) covered by a JVM test; Switch run-through, a mod on the console, docked mode, sleep/wake and a `continue.sav` read by FTL PC still to be checked |

## How it works

The engine is Kotlin/JVM and the Switch has no JVM, so the JVM bytecode is transpiled to C++ with
[Clearwing VM](https://github.com/SwitchGDX/clearwing-vm) (the "VM" behind SwitchGDX) and compiled
with devkitA64. The pipeline, driven by Gradle from the `switch/` module:

```
Kotlin/Java sources ──► JVM classes ──► ProGuard (shrink only) ──► Clearwing transpiler ──► C++20
        ──► CMake (devkitPro Switch.cmake | host SDL2) ──► FasterThanLight-nx.nro | ./WormholeNX
```

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the details and
[docs/RUNTIME_GAPS.md](docs/RUNTIME_GAPS.md) for the JDK APIs the Clearwing runtime lacks.

## Building

Prerequisites (Linux / WSL2):

- JDK 17 (`gradle.properties` points `org.gradle.java.home` at it; adjust for your machine)
- devkitPro pacman with `switch-dev switch-mesa switch-libdrm_nouveau switch-glad switch-openal-soft
  switch-sdl2 switch-zlib switch-zziplib dkp-toolchain-vars`, `DEVKITPRO=/opt/devkitpro`
  (openal-soft is built with its SDL2 backend, so SDL2 is linked on the Switch too)
- libffi cross-built for the Switch into `$DEVKITPRO/portlibs/switch` (see docs/ARCHITECTURE.md)
- host: cmake ≥ 3.22, ninja, rsync, SDL2, zziplib, libffi development packages (desktop target)
- optional: `ccache`; when it is on `PATH` the Gradle build passes it to CMake as the compiler
  launcher for both the host and the Switch compilers (a header or flag change otherwise
  recompiles all ~2400 generated files)
- `-Pwormhole.runtimeChecks=false` builds without Clearwing's null / cast / bounds checks and
  line numbers (faster; a Java null dereference then crashes instead of throwing)
- `wormhole.buildRoot` (default `~/build/FTL_switch`; set it with `-P` or in
  `~/.gradle/gradle.properties`): where the transpiled C++ project and CMake build trees go. Keep it
  on a fast local filesystem.

```
./gradlew :switch:nro          # shrink + transpile + CMake → <buildRoot>/WormholeNX/build-switch/FasterThanLight-nx.nro
./gradlew :switch:packageNro   # the NRO + install guides zipped → <buildRoot>/release/FasterThanLight-nx-<version>.zip
./gradlew :switch:runDesktop   # same C++ built for the host with SDL2, runs it
./gradlew :switch:deploy       # nxlink --server to a Switch on the Homebrew Menu NetLoader
./gradlew :switch:ryujinx      # run the NRO in Ryujinx (ryujinxPath in local.properties)
./gradlew :engine:test         # JVM tests against the Steam ftl.dat (FTL_DAT env var to override)
```

The desktop binary (`<buildRoot>/WormholeNX/build-desktop/WormholeNX`) reads `ftl.dat` from
`sdmc/switch/wormhole/` next to it (or the path in `ProjectWormhole/ftl-path.txt`); set
`WORMHOLE_DUMP_DIR=<dir>` to dump a few rendered frames as PPM files for headless checks, and
`WORMHOLE_SCRIPT=<file>` to replay timed clicks and key presses (see docs/ARCHITECTURE.md).

`.github/workflows/build-nro.yml` runs `:switch:test` and `:switch:packageNro` in the
`devkitpro/devkita64` container (libffi is cross-built there with the recipe from
docs/ARCHITECTURE.md and cached); pushing an `nx-v*` tag (e.g. `nx-v0.1.0`; plain `v*` tags belong to the upstream Android releases) publishes the zip as a GitHub release. The
engine and l10n tests need a Steam `ftl.dat` and therefore only run locally.

The upstream Android port still lives in `app/` (opt in with `-PincludeAndroid=true`, needs an
Android SDK); its README is in [docs/ANDROID_README.md](docs/ANDROID_README.md).

## Running on a Switch

Launch the NRO in **application mode** (title override: hold R while starting a game) — the
album/applet mode does not give homebrew enough memory for the engine. Copy `ftl.dat` to
`sdmc:/switch/wormhole/ftl.dat`. Saves, mods and logs live under `sdmc:/switch/wormhole/`:
`log.txt`, `ProjectWormhole/` (profile, `run-save.xml`, the vanilla-format `continue.sav` written
at every Save + Quit and sector jump) and `ProjectWormhole/mods/`. Mods are Slipstream `.ftl`
files (or unpacked directories) placed there and listed one per line in
`ProjectWormhole/mods/order.txt`; without that file no mod is loaded.

A "LOADING..." label shows while the game starts, enters the hangar, starts or resumes a run
and changes beacon: the console loads everything synchronously, so those are pauses. The top-right
corner shows the battery level (`+` while charging, red at 15 % and below) and the frame rate.

Controls: touch as on Android (tap, long press = right click, two fingers = wheel); left stick
moves a cursor drawn with FTL's own pointer, A = left click, B = right click, X = space (pause),
Y = enter, D-pad = arrows, L/R and right stick = wheel, Plus = escape, Minus = tab. The cursor
appears after pad input and hides on touch. `sdmc:/switch/wormhole/controls.ini` changes the
cursor speed, dead zone and response curve, the right stick's wheel, and what each button does
(mouse clicks, wheel, or any key, so FTL's own hotkeys can go on spare buttons); the game writes a
commented example with the defaults on its first launch, and deleting the file restores them. `log.txt` gets a `perf:` line every 5 s (fps, worst
frame, GC runs and time, heap) and a `perf: slow frame` line for every frame of 80 ms or more
with what it loaded; include them when reporting slowdowns. A crash adds `crash:` lines (address,
native and Java stack), and the `exit:` lines show how far a shutdown got: send the whole file.

Ryujinx: its virtual SD card is `%AppData%\Ryujinx\sdcard`, so the same layout goes to
`sdcard\switch\wormhole\ftl.dat`; open the NRO with File → Load Application, or put it next
to `ftl.dat` and start it from the Homebrew Menu. Set `ryujinxPath` in `local.properties` for
`./gradlew :switch:ryujinx`.

## Translations

The game text is English only: the engine never reads a language file. `:l10n` turns a community
translation (a Slipstream `.ftl`, for example a French one) into a clean `translate_<lang>.ftl` for
the event dialogue and the tooltips, which you install like any mod (put it **first** in `order.txt`):

```
./gradlew :l10n:buildTranslation -Plang=fr -Psource=l10n/sources/<translation>.ftl -Pdat=<your ftl.dat>
./gradlew :l10n:verifyTranslation -Plang=fr -Pdat=<your ftl.dat>
```

Translations are their authors' work: none ships with this repository, and `l10n/sources/` is
git-ignored. See [docs/L10N.md](docs/L10N.md) for the scope, the checks and the limits.

## Licence

GNU General Public License v2.0 or (at your option) any later version, matching Project Wormhole
and Pocket Wormhole. Third-party components are listed in [NOTICE.md](NOTICE.md).

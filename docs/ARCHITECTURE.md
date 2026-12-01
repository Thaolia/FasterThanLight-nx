# Architecture — FasterThanLight NX (codename Wormhole NX, Switch port)

## Modules

| Path | Role |
|---|---|
| `app/` | Upstream Pocket Wormhole Android port, kept intact for reference and upstream syncs. Not built unless `-PincludeAndroid=true`. Still contains the engine sources until Phase 2 moves them to `engine/`. |
| `switch/` | Switch homebrew build: Kotlin launcher, Java `native` declarations, C++ natives, Clearwing config, ProGuard rules, CMake project. |
| `l10n/` | Host-only JVM tooling (never transpiled, not in the NRO): builds `translate_<lang>.ftl` from a community translation by reusing the engine's `SlipstreamPatcher`; `:l10n:buildTranslation`, `:l10n:verifyTranslation`, `:l10n:test`. See `docs/L10N.md`. |
| `engine/`, `jdk-extras/`, `third_party/`, `tests/` | Created by later phases (see `docs/PORTING_NOTES.md`). |
| `docs/` | This file, porting notes, runtime gaps, upstream Android README. |

## Build pipeline (`switch/build.gradle.kts`)

1. `classes` — Kotlin 1.9.10 with **`jvmTarget 11`** (the transpiler reads bytecode with an ASM7
   visitor, which rejects the `PermittedSubclasses` attribute Kotlin emits for sealed classes on JVM
   17) and javac 17 for the Java sources (they use Java 16 syntax and carry no such attribute);
   `kotlin.jvm.target.validation.mode=warning` allows the mixed targets. Kotlin flags `-Xlambdas=class
   -Xsam-conversions=class -Xstring-concat=inline` and javac `-XDstringConcat=inline` keep
   `invokedynamic` out of the bytecode (Clearwing supports only `LambdaMetafactory` and
   `StringConcatFactory` bootstraps).
2. `extractClearwingRuntime` — pulls `java/**` and `regexodus/**` out of the transpiler fat jar
   (`com.thelogicmaster.clearwing-vm:transpiler:v3.1.3`, JitPack) into `clearwing-runtime.jar`.
   Clearwing's `java.*` runtime is not published separately.
3. `shrink` — ProGuard 7.7 (`switch/proguard.pro`), shrink only, with the Clearwing runtime as the
   *library*. Clearwing transpiles every method of every class it keeps, so unused kotlin-stdlib
   methods calling JDK APIs the runtime lacks would otherwise abort the transpile. Every ProGuard
   warning about an unresolved class/method is a real runtime gap (see `docs/RUNTIME_GAPS.md`).
4. `transpile` — Clearwing with `--input shrunk.jar --source switch/src/main/java --config switch.json`,
   output in `<buildRoot>/gradle/switch/dist`, then `src/main/cpp` → `dist/src/native`,
   `third_party/stb` → `dist/src/native/stb`, `CMakeLists.txt`, `icon.jpg` and `src/main/romfs`
   → `dist/romfs`. `rsync --checksum` copies `dist/` into `<buildRoot>/WormholeNX/` so CMake only
   rebuilds what changed.
5. `nro` — `cmake --toolchain $DEVKITPRO/cmake/Switch.cmake` (official devkitPro toolchain) + Ninja;
   `nx_generate_nacp` / `nx_create_nro` (romfs + icon) produce `build-switch/FasterThanLight-nx.nro`
   (CMake cache variable `WORMHOLE_NRO_NAME`, set from `nroName`; the NACP title is `appTitle`,
   "FasterThanLight NX"; the C++ project, ELF and desktop binary keep the codename `WormholeNX`).
   `runDesktop` builds the same tree for the host with SDL2 and runs it. Both CMake invocations
   get `CMAKE_C/CXX_COMPILER_LAUNCHER=ccache` when `ccache` is on `PATH`, and
   `WORMHOLE_RUNTIME_CHECKS=ON|OFF` from `-Pwormhole.runtimeChecks` (default on): OFF compiles
   the transpiled code without Clearwing's null / cast / bounds checks and line numbers.
6. `packageNro` — zips `switch/wormhole/FasterThanLight-nx.nro` with the player guides
   `docs/release/README.md` / `LISEZMOI.md` and `LICENSE` into
   `<buildRoot>/release/FasterThanLight-nx-<version>.zip` (unzipped at the SD root, the NRO lands in
   the game's data folder, where the player adds `ftl.dat`).
7. `deploy` (nxlink `--server`) and `ryujinx` (`ryujinxPath` from `local.properties`).

`wormhole.buildRoot` (`-P` or `~/.gradle/gradle.properties`, not the repository's
`gradle.properties`) defaults to `~/build/FTL_switch`; the Gradle build dir of
`switch/` is redirected under it too. Keep it on ext4: the sources live on `/mnt/c` (9p) under WSL2.

## Generated C++ project layout (`<buildRoot>/WormholeNX`)

```
CMakeLists.txt            copied from switch/CMakeLists.txt
icon.jpg, romfs/          NRO icon (256x256 JPEG) and romfs contents (+ version.txt)
src/*.cpp, *.h            Clearwing VM runtime (Clearwing.h, GC, strings, threads, zip, jni...)
src/java/**, kotlin/**    transpiled runtime and library classes
src/com/pocketwormhole/** transpiled launcher / platform classes
src/native/               our C++ (SwitchNative.cpp) and the vendored glad loader (desktop only)
src/asmjit, ankerl, ...   runtime third-party sources bundled by Clearwing
build-desktop/, build-switch/   CMake build trees (excluded from rsync --delete)
```

## Native bindings (Clearwing conventions)

- A Java `native` method without an inline body becomes an `extern "C"` prototype; we implement it in
  `src/main/cpp/*.cpp` with the mangled name `SM_<pkg>_<Class>_<method>[_<param types>][_R_<return>]`
  (`M_` + `jobject self` for instance methods, `Array1_int` for `int[]`, `java_lang_String` for
  objects, `jbool/jint/jlong/jfloat/jobject` C++ types, `jcontext ctx` always first).
- Inline bodies (`native` method followed by a `/* C++ body */` comment on the same line, source dir
  passed with `--source`) are planned for the one-line GL / AL shims.
- Strings: `stringToNative(ctx, (jstring) obj)` / `stringFromNative(ctx, "...")`; arrays:
  `((jarray) obj)->data`, `->length`; direct buffers: `((java_nio_Buffer*) obj)->F_address`.
- Natives must not throw Java exceptions (Clearwing v3.1.3 unwinds with setjmp/longjmp); report
  failures by return value and throw from the Java side.
- Switch link line (static, dependents first): `glad openal SDL2 EGL glapi drm_nouveau zzip ffi
  zlib nx`. devkitPro's openal-soft is built with its SDL2 audio backend but `openal.pc` does not
  declare it: without `SDL2` after `openal` the link fails on `SDL_GetError` as soon as the engine
  references AL functions (the Hello Switch build never did).
- Switch post-link step: `tools/patch_ryujinx_mrs.py` rewrites libgcc's guarded GCS / SME
  instructions (`mrs gcspr_el0`, `gcspopm`, `mrs/msr tpidr2_el0`, `smstop`; dead code on hardware)
  so Ryujinx's JIT can translate C++ exception unwinding; see `docs/RUNTIME_GAPS.md`.
- GC thresholds are overridden with `-D` in `CMakeLists.txt` (`GC_HEAP_THRESHOLD` 768 MiB,
  `GC_HEAP_OOM_THRESHOLD` 1.5 GiB, `GC_MEM_THRESHOLD` 256 MiB, `GC_OBJECT_THRESHOLD` 4 M
  allocations); the Clearwing defaults (2.5 GiB / 100 MB / 1 M) assume gigabytes and, in
  flight, collected every 10 to 15 s for ~120 ms each (marking 1.1 to 1.6 M live objects), so
  the two growth thresholds are set for about a collection a minute. Past `GC_HEAP_THRESHOLD`
  the runtime collects on *every* allocation, so the heap (live objects plus the ones still
  awaiting the sweep, below) must stay well below it; play peaked at ~300 MiB with the old
  thresholds, the garbage waiting for a collection adds ~65 bytes per allocation.
- Sweep: the runtime's collection thread only runs finalizers and hands collected objects to
  `wormholePendingFree`; `SwitchNative.update()` erases and deletes them on the game thread with
  `wormholeSweepPending(3 ms)` every frame (patch in `switch/build.gradle.kts`, reasons in
  `docs/RUNTIME_GAPS.md`). The `perf:` line shows `sweep` ms/frame and the `pending` count.
- GC statistics: `patchClearwingRuntime` (`switch/build.gradle.kts`) adds `wormholeGcCount`,
  `wormholeGcNanos`, `wormholeGcMaxNanos`, `wormholeGcAllocations` and `wormholeObjectCount()` to
  `Clearwing.cpp` (the runtime's own GC prints sit behind `#if false`). `SwitchNative.cpp` turns
  them into one `perf:` line every 5 s in `log.txt` on both targets: `t=` seconds since the
  first frame, frames and fps, average and
  worst frame time, the average split `update` (game logic) / `render` / `swap` (vsync wait +
  `appletMainLoop`) / `sweep` per frame (`SwitchNative.perfFrameParts` from the game loop) with
  the objects swept and the erase / free cost per object, GC runs / total / worst time and
  objects `pending` deletion, heap MiB, live objects, allocations,
  then draw calls, GL buffer uploads and
  the time spent inside `glBufferData`/`glDraw*` per frame (counted in the `GL11`/`GL30` shims)
  and `RandomAccessFile` reads / KB / ms (jdk-extras, i.e. `ftl.dat` reads). Any frame of 80 ms
  or more also gets a `perf: slow frame N ms: update U render R | ...` line from
  `SwitchGameContainer` with what it loaded (`LoadStats` in the engine: images decoded and
  uploaded by `TextureLoader`, XML files parsed by `Datafile`, music streams opened and primed
  by `SoundManager` / `OpenALStreamPlayer`), or `no loads` when the time went to a collection or
  to the game itself, followed by `tex uploads N (KB) in ms, D draws in ms` (time inside
  `glTexImage2D`/`glTexSubImage2D` and inside the draw calls, counted in the `GL11` shim). A `perf: startup io`
  line gives the reads before the first frame and `SwitchGameContainer` logs `game.init`'s
  duration. Read them before touching a GC knob or guessing at a stall. The same patch step
  rewrites `Clearwing.h` so `pushStackFrame`/`popStackFrame` reset a frame's exception depth
  and moves the object sweep to the game thread (`docs/RUNTIME_GAPS.md`).

## Platform layer (`switch/src/main`)

- `SwitchLauncher` (main): `SwitchNative.init` (EGL / SDL2 window + GL context), applet-mode refusal,
  installs `SwitchPlatform`, the kXML2 `XmlParsers.readerFactory`, the romfs `XftlResources.opener`
  (`romfs:/resources/**`), creates `sdmc:/switch/wormhole/{ProjectWormhole,mods}`, writes
  `ftl-path.txt` when `sdmc:/switch/wormhole/ftl.dat` exists, then runs `SwitchGameContainer`.
- `SwitchGameContainer`: Java-owned loop — `SwitchInput.drainEvents/postUpdate`, `game.update`,
  clear + `game.render` straight into the 1280x720 surface, `drawPadCursor`, `SwitchNative.update()`
  (swap + poll), `SwitchInput.pollNative()`. GL base state and `ShaderProgramme.SHADER_SCREEN_SIZE`
  as on Android. `setCursor` only records the state's `Cursor`; `drawPadCursor` draws its `image`
  (+ `overlayImage`) at the input position on top of the frame while
  `SwitchInput.padCursorVisible`, falling back to `GameContent.getCursor("img/mouse/pointerInvalid.png")`
  (FTL's plain arrow) for states without a cursor such as the main menu. Hotspot = top-left pixel.
- `SwitchInput`: AndroidInput's gesture logic (deferred press, click-vs-drag slop, 450 ms long-press
  = right click, second finger = wheel) fed by a per-frame finger diff of libnx touch state, plus a
  controller cursor (left stick), A/B = left/right button, X = space, Y = enter, D-pad = arrows,
  L/R + right stick = wheel, Plus = escape, Minus = tab.
- `ControlsConfig` (`controls.ini` next to `ftl.dat`, read once by `SwitchLauncher`): cursor speed,
  stick dead zone, response curve (`tilt^curve`), right-stick wheel rate and direction, wheel
  button step, and one action per button (`button.<a|b|x|y|l|r|zl|zr|plus|minus|dpad_*|lstick|
  rstick> = left_click | right_click | wheel_up | wheel_down | <key> | none`; keys are GLFW codes
  injected like the pad's other keys). A missing file is written from `ControlsConfig.EXAMPLE`
  (the defaults, commented); unusable lines are logged with their number and keep the default.
  `SwitchInput` takes the instance; buttons bound to `left_click` press and release with the
  button (dragging), the others act on press. JVM tests in `tests/switch/kotlin` (the `switch`
  module's test source set): the example equals the defaults, bindings parse, bad lines are
  reported.
- `SwitchPlatform`: data under `sdmc:/switch/wormhole` (desktop: `./sdmc/switch/wormhole`), touch UI
  on, save transfer through the fixed `continue.sav` next to the data, and the engine's
  `showLoading()` hook routed to `SwitchGameContainer.showLoadingScreen()`: the current screen
  drawn again with a "LOADING..." label (the baked Roboto font, so it works before `ftl.dat` is
  open: the start-up shows the label alone on black) and presented through `SwitchNative.present()`
  (a bare swap, no input poll or script step) before the hangar, a run start or resume, and the
  beacon change of a jump. `WORMHOLE_DUMP_LOADING=1` dumps those frames on the desktop build.
- The applet loop keeps running through long freezes. It used to run once per frame only, so not
  at all during the 7 to 8 s of a modded hangar or run start; afterwards the console disconnected
  the attached Joy-Cons and showed its "wireless controllers can't be used in airplane mode"
  dialog (user report with FTL_Complete_Remaster + Hyperspace). Two paths now, serialised by one
  mutex (`runAppletLoop` in `SwitchNative.cpp`): `Datafile.read`/`parseXML` call
  `PlatformSpecific.loadingTick()`, which `SwitchPlatform` throttles to one
  `SwitchNative.serviceSystem()` per 100 ms; and an applet watchdog thread (core 1, priority
  0x2B, started by `init`, joined by `shutdown`) runs `appletMainLoop()` whenever the game thread
  has not for 250 ms, which covers the steps that read no file (the hardware log showed the
  disconnect right after a single 3.3 s collection, while a 6.7 s run start that read files did
  not disconnect). An exit request seen by either is returned by the next `update()`, and from
  then on neither calls `appletMainLoop()` again (the application is in the background by then and
  the call would wait forever for focus: the first watchdog builds hung there on HOME → close, so
  the system killed the process); the watchdog thread ends. Shutdown then runs
  `MainGame.shutdown()` (GL resources), stops the watchdog, closes OpenAL (context, then device,
  which joins openal-soft's SDL audio thread), `psm` and EGL, and logs `Shutdown complete`. The
  process exit then logs `exit: process exit handlers running` (an `atexit` handler registered at
  start-up), `exit: closing sockets and romfs` (`userAppExit`, which reopens `log.txt` in append
  mode: newlib's `exit()` has closed every `FILE` by then), then `exit: closing the default window
  (vi)` and `exit: window closed; …` from our copy of libnx's `__appExit` (same calls, same order;
  nothing can be logged after the SD card is unmounted). Between the two it closes every thread
  that has exited without being joined and logs those still running (every `threadCreate` and
  `__syscall_thread_create` is recorded through the linker's `--wrap`, with its entry function):
  Clearwing's GC `std::thread` is never joined, and an unclosed thread keeps its stack mapped as a
  mirror, leaving its heap pages inaccessible to hbmenu, which hbloader reloads into that heap
  (hbmenu crashed on its first write there at every exit). It also logs the file descriptors
  still open and closes the `sdmc` ones before the unmount: the engine never closes the mod zips. It then closes hid, time and
  applet before the SD card (libnx closes fs first) with a marker after each, and logs the memory
  regions of the program image and of the heap hbloader reloads the next NRO into, flagging any
  memory attribute (libnx locks its RELRO, attribute 0x10, on purpose). The watchdog also logs
  `stall: frame running for N s, game thread at: …` with the game thread's Java stack after 10 s
  of one frame, then every 30 s, since a hang never reaches the profile line. `quit-after.txt`
  keeps returning false once reached, because a loading screen may ignore one. A crash on any thread logs `crash: <kind> at pc=… (image+0x…), lr=…, fault
  address …`, the frame-pointer chain as ELF offsets (`addr2line -e WormholeNX.elf`) and the
  thread's Java frames (`__libnx_exception_handler` on its own 32 KiB stack; libnx then calls
  `svcBreak`, so Atmosphère still writes its crash report). Exit test: a file
  `sdmc:/switch/wormhole/quit-after.txt` holding a number of seconds ends the main loop that long
  after start-up (`test: quit-after …` lines), so Ryujinx can run the exit path. After a
  covered freeze of ~0.5 s or more `log.txt` gets `applet: the watchdog answered the system N time(s)`.
- Controller diagnostics (Switch only, `SwitchNative.cpp`): `log.txt` gets a `pad:` line whenever
  libnx reports a different controller set (connected, handheld, style set, attributes, active
  ids), a `touch:` line when fingers rest on the screen for 3 s (a held touch keeps the engine's
  left button down and hides the pad cursor) and when they lift, and a `pad: buttons ... pressed
  while N finger(s) touch the screen` line for presses made during a touch. The applet watchdog
  also samples the attached / player-1 controller every 100 ms from the HID shared memory and
  records each disconnect / reconnect with the time into the current frame, the GC phase
  (`wormholeGcPhase`, patched into `runGC`: waiting for the other Java threads, or marking and
  sweeping) and the engine's load step (`LoadStats.phase` → `PlatformSpecific.loadPhase` →
  `SwitchNative.setLoadPhase`: image decode, image upload, XML parse, music start); the game
  thread logs them as `hid: controller DISCONNECTED at t=… s, … s into the frame, during …`.
  It also records the application's focus (`appletGetFocusState()`) as `applet: FOCUS LOST …` /
  `applet: focus regained` lines in the same timeline, to tell whether the system's controller
  dialog takes the focus before or after the controllers drop; the watchdog only *tries* the
  applet-loop mutex, so it keeps sampling while the game thread waits out of focus.
  Disconnect lines also give the process memory (malloc in use / heap), which the `perf:`
  line now ends with too (`mem U / T MiB`: what malloc handed out / the heap libnx reserved, which is all of the application's memory; -1 on the desktop).
  Slow-frame profile (Switch): while a frame runs past 200 ms the watchdog samples the game
  thread's Java stack every 100 ms (Clearwing's `Context::frames[]`, whose static `FrameInfo`
  carries the qualified method name; the generated code keeps every `FrameInfo` on the native
  stack, so a frame is read only where `svcQueryMemory` says the memory is readable and its name
  kept only if it points into the program image, the string literal) and counts samples per top-three-frames
  signature; after a frame of 1 s or more the game thread logs `profile: N samples over a T s
  frame` and the eight heaviest signatures with their six innermost frames.
  Every collection of 300 ms or more logs its split over `runGC`'s own timestamps (both
  targets): `gc: N ms = wait …, roots …, classes …, statics …, stacks …, deep chains …, collect …`.
- `NativeLogSink`: engine `Log` → `SwitchNative.log` (stdout / nxlink + `log.txt`).
- Status overlay (`SwitchGameContainer.drawStatusOverlay`, drawn after the game and under the pad
  cursor): battery percent from `psm` (`SwitchNative.batteryPercent`/`batteryCharging`, read every
  5 s; SDL power info on the desktop) and the frames counted over one-second windows, yellow on a
  70 % black box in the top-right corner, red when the battery is at 15 % or less and not
  charging. Text in FTL's `fonts/JustinFont12Bold.font` once the game content exists (the baked
  Roboto has no `%` nor `+`; it is the fallback, without them, on the ftl.dat-selection screen).
  Always on on the Switch; on the desktop only with `WORMHOLE_STATUS_OVERLAY` set, so the replays'
  reference frames stay comparable.
- Build identity: the transpile task writes `romfs/version.txt` (`<app> <version>, commit
  <git describe --always --dirty>, built <local time>`) and `SwitchLauncher` logs it as
  `Build: …` right after the GL context, so every `log.txt` says which build wrote it (two
  consecutive NROs can have the same size).
- `NativeFloatWriter`: `BulkRenderer.floatWriter` installed by the launcher; `NativeBuffers.putFloats`
  copies an image's 48 vertex floats into the direct buffer with one `memcpy` instead of 48
  transpiled `ByteBuffer.putFloat` calls (the hottest render-path item in the desktop profile).
- `NativePngImageData`: the `ImageDataFactory` provider installed by the launcher; decodes PNGs
  with stb_image (`third_party/stb`, PNG only) through inline natives and writes the
  power-of-two-padded, alpha-premultiplied, edge-replicated RGBA buffer in one native pass.
  It implements the engine's `PreparedImageData` marker so `TextureLoader` skips its own
  per-pixel passes (which ran through `ByteBuffer` calls in transpiled code, seconds per screen).
  Images small enough for an atlas (`AtlasableImageData`: both sides ≤ 2046 px, area ≤ 512×512)
  are decoded instead as a `(w+2)×(h+2)` buffer with a one-pixel replicated-edge gutter and
  packed by `TextureLoader` into shared 2048×2048 RGBA8 textures (`TextureAtlas`, shelf packer,
  `glTexSubImage2D`; one `TextureAtlasSet` per `ResourceContext`, freed with it), so draws of
  different sprites batch into one call; larger images (backgrounds, big hulls) keep their own
  texture. `Image.sheetX/sheetY` keep the position inside the loaded PNG for the crew code that
  reads a frame out of another sheet. Colour fills (`Graphics.fillRect`, `drawRect`, axis-aligned
  `drawLine`, `drawCustomQuads`: beams, the flagship's jump arc), text (`SILFontLoader`; the
  Latin glyph sheets are atlas cells too) and window tiles ride that same image batch — fills as
  quads of a 2×2 white texel every atlas reserves (`Texture.solidU/V`) — so a frame is a few
  draw calls instead of hundreds; ovals, arcs and diagonal lines keep the colour renderers and
  flush the batch first.
- `org.lwjgl.*` stand-ins: `GL11/GL12/GL20/GL30`, `AL10/AL11/ALC10`, `BufferUtils`, `MemoryUtil`,
  `GLFW` constants, `Platform` — inline Clearwing natives over glad / openal-soft;
  `NativeBuffers.address()` gives LWJGL's "address + position" pointer and keeps null buffers safe.
  Image draws are batched by `Graphics` per (texture, filtering) and flushed before any other
  draw or GL state change and at the end of the frame (`SwitchGameContainer` calls
  `g.flushImages()`), so the `draws/frame` figure in the perf line counts batches, not images.
  The GL shims keep binding caches for the 2D texture, the current programme, the VAO and
  `GL_ARRAY_BUFFER`: rebinding the current object is skipped and a bind of 0 is not forwarded
  (lazy unbind; nothing in the engine draws or uploads with "nothing bound", the next real bind
  restores the state), deletes clear the cache. The element buffer binding is VAO state and is
  never cached. `glBufferSubData` and the data-less `glBufferData(size)` feed the renderers'
  vertex ring, `glTexSubImage2D` the texture atlases. The Android shim in `app/` mirrors the
  three new entry points.
- `org.slf4j` two-class stand-in for Slipstream's logging (API only in `engine`).
- `SwitchNative.cpp`: Switch = EGL over `nwindowGetDefault()`, core 4.3 → 3.3, depth 24 / stencil 8,
  `gladLoadGL()`, `padUpdate` + `hidGetTouchScreenStates`, sticks, `appletMainLoop`; desktop = SDL2
  window, mouse = one finger, keyboard = pad buttons (Escape = Plus, Enter = A, Backspace = B,
  Space = X, Tab = Y, arrows = D-pad) with libnx `HidNpadButton` bit positions. Desktop-only
  verification aids: `WORMHOLE_DUMP_DIR=<dir>` writes frames 10/60/180/420/900/1800/3600 as
  `frame_NNNN.ppm` (`glReadPixels` of the back buffer), and the frame count / average fps is
  printed at shutdown. `WORMHOLE_SCRIPT=<file>` replays timed input on the desktop build
  (`<ms> click x y`, `down/up/move`, `key <glfw code> [char]`, `type <text>`, `button <libnx
  bit>`, `dump <name>`, `log`, `quit`): mouse events become the single finger, keys go through
  `SwitchInput.injectKeyPress` like the pad's, so the debug console can be driven (`key 96`,
  `type event`, `key 257`); `stick <x> <y>` holds the left stick at a position (-1..1, y up)
  until the next `stick`, which drives the controller cursor. For Ryujinx,
  `tools/ryujinx_capture.ps1` (run through `powershell.exe` from WSL) saves a DPI-correct capture
  of the emulator window to `%TEMP%\ryujinx_shot.png`; the guest log is
  `sdcard\switch\wormhole\log.txt`. Both targets write the `perf:` statistics line (see GC
  knobs above) every 5 s.

## jdk-extras (what the Clearwing runtime lacks)

`java.io.{OutputStreamWriter (+Charset/+CharsetEncoder ctors), RandomAccessFile (real, inline
natives over `FILE*`), FilterWriter}`, `java.util.zip.ZipFile` (zziplib, inline natives: block reads instead of the runtime's one call
per byte, entry lookup by map), `java.nio.charset.{Charset (+name(), windows-1252,
newEncoder), CharsetEncoder, *Exception}`, `java.nio.file.{Path (of→Paths), Paths, UnixPath, Files,
StandardOpenOption, StandardCopyOption, FileVisitOption, *Exception}`,
`java.nio.file.attribute.{BasicFileAttributes, FileAttribute, FileTime}`, `java.util.Collection`
(+`stream()`, `removeIf`), `java.util.Base64`, `java.util.logging.{Logger, Level}`,
`java.util.stream.{Stream (interface), ListStream (eager), Collector, Collectors}`,
`java.text.BreakIterator`, `java.lang.Enum` (working `getDeclaringClass()`),
`java.lang.reflect.{Method (+getParameters), Parameter}`,
`org.xml.sax.**` (public-domain SAX2 interfaces), `javax.xml.{XMLConstants, parsers.*,
validation.*}` stubs, `com.pocketwormhole.nx.xml.{KXmlSaxReader, KXmlReaderFactory}` (JDOM2 over
kXML2 / XmlPull jars). Compiled with `-source 8` against the runtime minus the overridden classes
as boot class path. The `jvmBridge` configuration exposes only the `com.pocketwormhole.**` classes
to `:engine` tests: the `java.*` overrides must never reach a JVM compile classpath, where they
shadow the JDK (`Files.createTempDirectory` stops resolving).

## libffi for the Switch (one-time)

Clearwing's reflection uses libffi, which devkitPro does not package:

```
export DEVKITPRO=/opt/devkitpro
source $DEVKITPRO/switchvars.sh            # must come AFTER exporting DEVKITPRO
export LDFLAGS="$LDFLAGS -specs=$DEVKITPRO/libnx/switch.specs" CHOST=aarch64-none-elf
./configure --prefix=$DEVKITPRO/portlibs/switch --host=aarch64-none-elf --disable-shared --enable-static --disable-docs
make -j8
sudo cp aarch64-none-elf/include/ffi.h aarch64-none-elf/include/ffitarget.h $DEVKITPRO/portlibs/switch/include/
sudo cp aarch64-none-elf/.libs/libffi.a $DEVKITPRO/portlibs/switch/lib/
sudo cp aarch64-none-elf/libffi.pc $DEVKITPRO/portlibs/switch/lib/pkgconfig/
```

## Icon

`switch/icon.svg` is the source of the NRO icon (original artwork: no Subset Games material);
`switch/icon.jpg` is its 256x256 rendering, committed because the build only copies it. Re-render
after editing the SVG with cairosvg (ImageMagick's built-in SVG renderer drops the gradients):

```
python3 -c "import cairosvg; cairosvg.svg2png(url='switch/icon.svg', write_to='icon.png', output_width=256, output_height=256)"
convert icon.png -background '#05070f' -flatten -quality 92 switch/icon.jpg
```

## Continuous integration

`.github/workflows/build-nro.yml` builds on every push to `main`, every pull request and on demand,
in the `devkitpro/devkita64` container: devkitPro packages from the Building list of the README,
libffi cross-built with the recipe above (version and sha256 pinned in the workflow, result cached),
Temurin JDK 17 (passed as `-Dorg.gradle.java.home`, since the repository's `gradle.properties`
points at a Debian path), `wormhole.buildRoot` inside the workspace and ccache cached between runs.
It runs `:switch:test :switch:packageNro` and uploads the archive contents as the
`FasterThanLight-nx-<version>` artifact. A `v*` or `nx-v*` tag also sets the version (`-Pwormhole.version`, `v1.0` -> 1.0; the local `v0.x` tags fetched from upstream are the Android releases, never push them) and creates a GitHub release with the zip.
`:engine:test` and `:l10n:test` need a Steam `ftl.dat`, which never goes to CI: run them locally.

The raw job logs need admin rights on the repository; `.github/ci/run-logged.sh` wraps the package
sync, the libffi build and Gradle, and publishes the exit status plus the cause (ProGuard/compiler
errors, Gradle's "What went wrong") as annotations, readable through the public API
(`/repos/<owner>/<repo>/check-runs/<job id>/annotations`). `pkg.devkitpro.org` sometimes answers
403 to runners: the sync is retried, then the step only fails if a required library is missing.

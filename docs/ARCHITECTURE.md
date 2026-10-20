# Architecture — Wormhole NX (Switch port)

## Modules

| Path | Role |
|---|---|
| `app/` | Upstream Pocket Wormhole Android port, kept intact for reference and upstream syncs. Not built unless `-PincludeAndroid=true`. Still contains the engine sources until Phase 2 moves them to `engine/`. |
| `switch/` | Switch homebrew build: Kotlin launcher, Java `native` declarations, C++ natives, Clearwing config, ProGuard rules, CMake project. |
| `engine/`, `jdk-extras/`, `third_party/`, `tests/` | Created by later phases (see `docs/PORTING_NOTES.md`). |
| `docs/` | This file, porting notes, runtime gaps, upstream Android README. |

## Build pipeline (`switch/build.gradle.kts`)

1. `classes` — Kotlin 1.9.10 / Java 17 compile. Kotlin flags `-Xlambdas=class -Xsam-conversions=class
   -Xstring-concat=inline` and javac `-XDstringConcat=inline` keep `invokedynamic` out of the bytecode
   (Clearwing supports only `LambdaMetafactory` and `StringConcatFactory` bootstraps).
2. `extractClearwingRuntime` — pulls `java/**` and `regexodus/**` out of the transpiler fat jar
   (`com.thelogicmaster.clearwing-vm:transpiler:v3.1.3`, JitPack) into `clearwing-runtime.jar`.
   Clearwing's `java.*` runtime is not published separately.
3. `shrink` — ProGuard 7.7 (`switch/proguard.pro`), shrink only, with the Clearwing runtime as the
   *library*. Clearwing transpiles every method of every class it keeps, so unused kotlin-stdlib
   methods calling JDK APIs the runtime lacks would otherwise abort the transpile. Every ProGuard
   warning about an unresolved class/method is a real runtime gap (see `docs/RUNTIME_GAPS.md`).
4. `transpile` — Clearwing with `--input shrunk.jar --source switch/src/main/java --config switch.json`,
   output in `<buildRoot>/gradle/switch/dist`, then `src/main/cpp` → `dist/src/native`,
   `CMakeLists.txt`, `icon.jpg` and `src/main/romfs` → `dist/romfs`. `rsync --checksum` copies
   `dist/` into `<buildRoot>/WormholeNX/` so CMake only rebuilds what changed.
5. `nro` — `cmake --toolchain $DEVKITPRO/cmake/Switch.cmake` (official devkitPro toolchain) + Ninja;
   `nx_generate_nacp` / `nx_create_nro` (romfs + icon) produce `build-switch/WormholeNX.nro`.
   `runDesktop` builds the same tree for the host with SDL2 and runs it.
6. `deploy` (nxlink `--server`) and `ryujinx` (`ryujinxPath` from `local.properties`).

`wormhole.buildRoot` (gradle.properties) defaults to `~/build/FTL_switch`; the Gradle build dir of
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
- GC thresholds are overridden with `-D` in `CMakeLists.txt` (`GC_HEAP_THRESHOLD` 384 MiB,
  `GC_HEAP_OOM_THRESHOLD` 1 GiB, `GC_MEM_THRESHOLD` 64 MiB); the Clearwing defaults assume gigabytes.

## Platform layer (Phase 1 state)

`SwitchNative.cpp`:
- Switch: EGL over `nwindowGetDefault()`, `EGL_OPENGL_API`, core profile 4.3 (falls back to 3.3),
  depth 24 / stencil 8, `gladLoadGL()` from `switch-glad`; `padConfigureInput` + `padUpdate`,
  `hidGetTouchScreenStates` (up to 16 fingers, id/x/y triples); `appletMainLoop()` drives exit;
  `userAppInit` does `romfsInit`, `socketInitializeDefault`, `nxlinkStdio`.
- Desktop: SDL2 window + `SDL_GL_CreateContext` (4.3 → 3.3 core), vendored glad loader, mouse =
  one finger, keyboard = pad buttons (Escape = Plus, Enter = A, Backspace = B, Space = X, Tab = Y,
  arrows = D-pad) using libnx `HidNpadButton` bit positions.
- Data root: `sdmc:/switch/wormhole` (Switch) / `./sdmc/switch/wormhole` (desktop); `log.txt` there.

Java owns the main loop (`SwitchLauncher.main`): `while (SwitchNative.update()) { ... }`.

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

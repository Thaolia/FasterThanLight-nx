# Nintendo Switch homebrew (libnx / devkitPro) — rules learned on Wormhole NX

Rules for any Switch 1 homebrew project built with devkitPro + libnx, verified on this port
(2026-10-20 to 2026-10-22). The last section is specific to Clearwing VM (JVM bytecode → C++); skip
it for plain C/C++ projects. Each rule cost at least one build/test round trip to learn.

## Toolchain and environment

- Install devkitPro pacman through its apt repository; `install-devkitpro-pacman` and the key URL
  are blocked by Cloudflare for curl's default user agent: fetch them with `curl -A "dkp apt"`.
- `export DEVKITPRO=/opt/devkitpro` *before* `source .../switchvars.sh`, otherwise the portlibs
  include paths come out empty (`-I/portlibs/...`).
- `switch-openal-soft` is built with its SDL2 backend but `openal.pc` does not say so: link `SDL2`
  right after `openal`, or the first AL call fails at link time (`undefined reference to SDL_*`).
- Libraries missing from the pacman repos (libffi here) are cross-built into
  `$DEVKITPRO/portlibs/switch` with `--host=aarch64-none-elf` and the switchvars flags; check the
  `.a` exists before reinstalling anything.
- GCC 16's libgcc contains guarded GCS/SME instructions (`mrs gcspr_el0`, `gcspopm`,
  `tpidr2_el0`, `smstop`) that never run on hardware but abort Ryujinx's JIT when C++ exceptions
  unwind: patch them out of the ELF after linking (see `switch/tools/patch_ryujinx_mrs.py`).
- Use ccache as the CMake compiler launcher for both host and devkitA64 builds; never put a
  per-build value (commit hash, date) in a compile definition: every file would miss the cache.
  Put such values in a romfs file instead.
- devkitPro's `nx_create_nro(... ROMFS dir)` does not depend on the files in that dir: when only
  romfs changed, the build keeps the old NRO. Delete the `.nro` before each build.
- Keep the build tree on a native Linux filesystem (ext4), not on `/mnt/c` (9p) under WSL2.

- CI (GitHub Actions, `devkitpro/devkita64` container): `pkg.devkitpro.org` intermittently returns
  403 to runners, so retry the pacman sync and accept the image's preinstalled portlibs; a repo
  edited from NTFS (`core.fileMode=false`) commits `gradlew` as 644 (`git update-index --chmod=+x`);
  `upload-artifact@v4` skips dot-directories; a clean build exposes task outputs read in `doFirst`
  without a declared input (declare the configuration with `inputs.files(...)`). Raw logs need
  admin rights: publish failure causes as `::error` annotations.

## Platform behaviour (libnx)

- Run in **application mode** (title override: hold R while launching a game); applet mode
  (album) gives a fraction of the memory. Detect it with `appletGetAppletType()` and refuse
  cleanly instead of crashing later.
- libnx maps *all* of the application's memory as the heap at start-up, so
  `svcGetInfo(InfoType_UsedMemorySize)` always equals the total. Measure real use with
  `mallinfo().uordblks`.
- `std::thread` / `threadCreate` with the default core put the new thread on the *creator's*
  core. Pin worker threads explicitly (`svcSetThreadCoreMask`, or the core argument of
  `threadCreate`); applications get cores 0-2.
- newlib has one malloc lock: never run a massive malloc/free loop (e.g. freeing a million
  objects) on one thread while another thread allocates; everything that allocates, Mesa's GL
  calls included, slows down 20-40×. Batch the frees on the allocating thread, in time slices.
- `appletMainLoop()`: once one call has returned false (exit requested), **never call it again**
  from any thread. The app is in the background by then and the next call waits forever for focus;
  the system eventually kills the process and the attached controllers stay disconnected in the
  HOME menu. If several threads service the applet loop, serialise them with a mutex and an
  "exit seen" flag checked under it.
- On exit, in order: stop and join every thread you created, close OpenAL (make no context
  current, destroy the context, close the device — this joins openal-soft's SDL audio thread),
  `psmExit()` and other services you opened, then EGL. Log a final "Shutdown complete" line so a
  user's log proves the exit was clean.
- Input: `padConfigureInput(1, HidNpadStyleSet_NpadStandard)` + `padInitializeDefault()` covers
  the attached Joy-Cons (handheld) and player 1. Read the touch screen too and arbitrate: a finger
  resting on the screen keeps a synthesised left button down, which makes the pad's "click" a no-op.
- Log crashes yourself: define `__libnx_exception_handler(ThreadExceptionDump *)` plus
  `__nx_exception_stack` / `__nx_exception_stack_size` (32 KiB: the handler formats text and
  writes a file), and log `pc` / `lr` / `far` as offsets from the program image, the frame-pointer
  chain, and the VM's own frames if any. libnx calls `svcBreak` afterwards, so Atmosphère's crash
  report is still written.
- newlib's `exit()` runs the `atexit` handlers, then closes every `FILE`, then libnx calls
  `userAppExit()` and closes its services: a log `FILE*` kept open is dead in `userAppExit`;
  reopen the file in append mode there. Exit markers at each stage (atexit handler registered at
  start-up, `userAppExit`) show where a process that "quits with an error" actually died.
- Before the SD card is unmounted at exit, close every file still open on it (walk newlib's
  descriptors with `__get_handle(fd)` and `devoptab_list[handle->device]->name`): VM-style code
  rarely closes what it opened for the whole session (here the mod zips). Also check that no
  thread you or a library started is still running (`-Wl,--wrap=threadCreate` and
  `--wrap=__syscall_thread_create` to record them).
- Join or `threadClose` every thread before the NRO returns, even ones that have already exited:
  libnx maps each thread's stack as a mirror and the heap pages behind it stay inaccessible until
  `threadClose`. hbloader then reloads hbmenu into that heap and hbmenu crashes on its first write
  (`2168-0002` at `nx-hbmenu + 0x23afc`, the whole application closes). A VM runtime's GC thread
  that is never joined is enough. Read `atmosphere/crash_reports`: the process is `hbloader` and the
  module tells whether the NRO or hbmenu crashed.
- Returning to the HOME menu with an error popup instead of the Homebrew Menu means the process
  crashed: an NRO run by hbloader exits back to it (`envIsNso()` is false, so libnx does not call
  `ISelfController::Exit`). Ryujinx loads an NRO without hbloader, calls that Exit and does not
  show the difference.
- Battery: `psmInitialize()`, `psmGetBatteryChargePercentage()`, `psmGetChargerType()` (charging
  when not `PsmChargerType_Unconnected`), `psmExit()` at shutdown.
- romfs paths carry a device prefix (`romfs:/...`): code that parses paths itself (a java.nio
  `Path` implementation, URI helpers) may reject them; plain `fopen`/`FileInputStream` work.
- Graphics: EGL on `nwindowGetDefault()` with a desktop **OpenGL 4.3 core** context works (Mesa
  20.1 / nouveau, GLSL 330). Each draw call costs ~20 µs in the driver: batch by texture, pack
  small images into texture atlases, draw solid fills as quads of a white texel in the same
  batch, cache bindings, stream vertices with `glBufferSubData` into a ring instead of
  `glBufferData` per draw. Going from ~500 to ~25 draws per frame took this game from 26-34 to
  39-48 fps in flight on the console.
- Audio streams refilled from the game loop starve after any frame longer than their queued
  buffers (~1.1 s here): the log then fills with "source not PLAYING". Treat that as a symptom of
  frame stalls, not an audio bug.
- With very large mods the console disconnected the *attached* Joy-Cons and showed its "wireless
  controllers can't be used in airplane mode" dialog during long loading frames (7-9 s). Servicing
  the applet loop from a watchdog thread did not help; the dialog went away once those frames got
  short (the mod zips had been read one byte at a time, see the Clearwing `ZipFile` rule below),
  confirmed on the console 2026-10-23. Keep every frame short; to investigate such a drop, sample
  `hidGetNpadStyleSet()` every 100 ms from a watchdog thread and log what the app was doing.

## Native C++ pitfalls on devkitA64

- A declaration of a global defined elsewhere must not sit inside an anonymous namespace: the
  host linker may tolerate it, the Switch link (PIE) fails with "relocation ... may bind
  externally" / "undefined reference to `(anonymous namespace)::...`". Declare such externs at
  file scope.
- A function added inside an `extern "C"` block has C linkage: declare it `extern "C"` on the
  using side too.
- Two consecutive NROs can have exactly the same size: never identify a build by size. Write the
  commit (`git describe --always --dirty`) and build time into a romfs file and log it at start-up;
  check that line first in every log a user sends. Grep the NRO for a new log string
  (`strings app.nro | grep ...`) before handing it over.

## Verification workflow

- Build the same C++ for the desktop (SDL2 + GL) and test there first: scripted input
  (`WORMHOLE_SCRIPT`-style: timed clicks, keys, typed text, named frame dumps) and frame dumps
  through `glReadPixels` (PPM → PNG with `convert`, then look at them). Root-window screenshots
  do not work under WSLg.
- Compare dumped frames with `compare -metric AE` against references; animated screens can have
  several valid states: keep one reference per state and rerun before blaming a change.
- Replays are timing-sensitive: check `/proc/loadavg` first (other processes on a shared machine
  made scripted clicks land before the screen loaded), prefer the Release binary, and never
  auto-retry a scenario that consumes state (a "continue saved game" replay eats the save).
- Desktop Debug (-O0) timings mean nothing; desktop Release is closer, but under WSLg GL runs on
  llvmpipe (software), so only the CPU-side share of a desktop profile transfers to the console.
- Ryujinx cannot click through a game: give the app a test hook (here a `quit-after.txt` on the
  SD card holding seconds) to exercise paths such as the exit, and read the emulator's log for
  guest errors after the app's last line.
- Ryujinx: launch `Ryujinx.exe` from WSL with the NRO on its virtual SD card
  (`%AppData%\Ryujinx\sdcard`), read the app's own log there, capture the window with a
  **DPI-aware** script (`SetProcessDPIAware`, or the capture is zoomed/cropped at 125 % scaling),
  disable `check_updates_on_start`. Use it to prove boot, rendering and logs; it does not
  reproduce controller, timing or memory behaviour of the console.
- Give the user the NRO from one fixed hand-off folder, never the emulator's SD card that the
  test scripts overwrite. Report hardware results only from the user's own runs and logs.
- Make the app's log self-explaining: a periodic `perf:` line (fps, worst frame, update / render
  / swap split, GC, heap, objects, draws, GL time, I/O, memory), a line per frame above ~80 ms
  saying what it loaded, controller connect/disconnect lines with timestamps. Every console
  question then costs one user run instead of several.

## Shell and tooling (Claude Code sessions)

- `pkill -f pattern` kills the calling shell when the pattern appears in its own command line;
  write `pkill -f "[r]un.sh"`.
- Never run two Gradle builds of the same project at once: the second wipes the first's class
  output mid-compile.
- Long builds and replays go to background commands; wait for their notification instead of
  polling or sleeping.

## Clearwing VM (JVM bytecode → C++) specifics

- Pin the transpiler version (`com.thelogicmaster.clearwing-vm:transpiler:v3.1.3`); master is a
  mid-refactor WIP. A missing JDK method is a hard "Method not resolved" at transpile time.
- Run ProGuard (shrink only, no `-dontwarn` on `java.*`) before transpiling: its warnings are the
  exact list of runtime gaps. Provide missing classes in a `jdk-extras` module compiled against
  the Clearwing runtime as bootclasspath (exclude the redefined classes from that jar, or javac
  keeps resolving the originals); inspect runtime classes with
  `javap -bootclasspath <fatjar> -cp <fatjar>`, never against the host JDK.
- Kotlin must target JVM 11 (the ASM 7 visitor rejects `PermittedSubclasses` from JVM 17
  `sealed`); compile lambdas/SAM/string concat as classes / inline (`-Xlambdas=class
  -Xsam-conversions=class -Xstring-concat=inline`); no records, no pattern `switch`.
- Runtime stubs and gaps met on v3.1.3: `RandomAccessFile` throws, `File.renameTo` always
  returns false, `Enum.getDeclaringClass()` returns null, annotation instances miss their own
  methods, `java.nio.file` / `java.util.stream` absent, `String.isBlank/strip` absent,
  `Formatter` without `%n`, `System.getProperty("user.home")` null, `getenv` empty, RegExodus
  rejects `\p{Digit}` (so Kotlin's `toFloatOrNull()` fails: parse in a try instead). Add a source
  lint test for the ones the JVM tests cannot catch.
- A `try` with both `catch` and `finally` over the same range unwinds to the `finally` first:
  avoid that shape. The generated code can also leave a stale exception frame after a `return`
  inside `try`; reset the exception frame depth in push/pop stack frame (runtime patch).
- `useValueChecks` / `useLineNumbers` are tested with `#ifdef` and therefore always on; patch to
  `#if` if you want them off (no measurable gain here).
- GC: thresholds are compile definitions with desktop-sized defaults (collect every allocation
  past `GC_HEAP_THRESHOLD`): set them for the console; its own statistics are all under
  `#if false`, so patch counters in; direct ByteBuffers are not counted in its heap; the stock
  collector thread frees objects one lock at a time (see the malloc rule above): free them on the
  game thread in slices. Patch the generated runtime idempotently from the build script
  (`patchFile` with exact anchors that fail loudly when the runtime changes).
- The runtime's `java.util.zip.ZipFile` (zziplib) has only a one-byte `read()`: one native call
  and one `zzip_file_read` (a syscall for a stored entry) per byte, and `getEntry` is a linear
  scan. Large mod zips took seconds per screen on the console; replace the class with block reads
  (`zzip_file_read` into the Java array) and a name map.
- Every string literal use goes through a mutex + setjmp pool lookup: put a thread-local cache in
  front of it. Bulk-copy floats into direct buffers with one native `memcpy` rather than
  per-element `ByteBuffer.putFloat` calls.

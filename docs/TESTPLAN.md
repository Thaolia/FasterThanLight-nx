# Test plan

## Headless desktop scenarios (`WORMHOLE_SCRIPT`)

The transpiled desktop build replays timed input from a script (format in
`docs/ARCHITECTURE.md`, platform layer section) and dumps named frames to `WORMHOLE_DUMP_DIR`.
Run from `<buildRoot>/WormholeNX` after `./gradlew :switch:transpile` and a desktop CMake build:

```
WORMHOLE_SCRIPT=<repo>/tests/desktop/scripts/ambush_fight.txt WORMHOLE_DUMP_DIR=/tmp/frames \
  timeout -s INT 80 ./build-desktop/WormholeNX
for f in /tmp/frames/*.ppm; do convert "$f" "${f%.ppm}.png"; done
```

| Script | Path exercised | Expected dumps |
|---|---|---|
| `tests/desktop/scripts/menu_hangar.txt` | main menu → NEW GAME → hangar | `frame_menu` (title, NEW GAME…QUIT), `frame_hangar` (Kestrel A, EASY/NORMAL/HARD, START) |
| `tests/desktop/scripts/ambush_fight.txt` | hangar → START → intro dialogue → debug console `event TRAP_BEACON` → option 1 → autofire + targets | `frame_fight0` (Pirate Fighter in the TARGET panel), `frame_fight1..6` (weapons charging, missiles fired, hits on both ships, fires, hull damage) |
| `tests/desktop/scripts/pad_cursor.txt` | main menu → left stick moves the controller cursor up-left → a click (touch) hides it | `frame_padcursor` (FTL's arrow pointer up-left of the centre), `frame_padcursor_hidden` (no pointer) |
| `tests/desktop/scripts/save_quit.txt` | NEW GAME → START → Escape → SAVE+QUIT (485, 478) | `frame_menu_after_save` (menu with CONTINUE on top); `ProjectWormhole/run-save.xml` and `continue.sav` written |
| `tests/desktop/scripts/continue_run.txt` | second launch after the above: CONTINUE (1095, 305) | `frame_continued` (the saved run in flight, intro dialogue open); the saves are consumed |
| `tests/desktop/scripts/tooltip_hold.txt` | NEW GAME → START → intro option 1 → hold a finger on the hull bar, then on the scrap counter (the script's mouse only reports while down) | `frame_hover_hull` (`tooltip_hull`), `frame_hover_scrap` (`tooltip_scrapCount`): run it with a translation mod installed (`docs/L10N.md`) to see the translated and the untranslated tooltip side by side |

Facts the scripts rely on (1280x720 logical coordinates):

- Main menu NEW GAME at (1095, 305); hangar START at (1185, 50) with NORMAL preselected.
  **Only from a fresh state**: a saved run adds CONTINUE at the top of the menu and shifts
  NEW GAME to (1095, 367), so the same click resumes the old run instead. Delete
  `sdmc/switch/wormhole/ProjectWormhole/{run-save.xml,continue.sav}` before every replay (the
  profile may stay).
- `continue_run.txt` consumes the saves: a harness that relaunches a replay (eg when the WSLg
  audio device is missing and the log says "Sound initialisation failure") must not retry this
  scenario, or must replay `save_quit.txt` before each attempt — the second attempt otherwise
  starts without a save, (1095, 305) is NEW GAME again and the dump shows the hangar. The game
  runs silently without audio, so the retry is not needed. All five scripts replayed on the
  Release binary with the atlas build (2026-10-21).
- Dialogue options are chosen with the number keys (`key 49 1`); the game keeps running after a
  dialogue closes, and Space (`key 32 space`) toggles pause.
- Debug console: backtick (`key 96`) opens/closes it; `event` + Enter prompts `EVENT>`, an exact
  event id + Enter runs it; `TRAP_BEACON` spawns a hostile pirate at once. Mouse input is blocked
  while the console is open.
- Touch-UI autofire: tap AUTOFIRE (860, 657), tap the weapons to toggle them, tap AUTOFIRE again;
  targeting is "tap weapon, tap enemy room, tap again to confirm".
- Pause menu (Escape, `key 256`) buttons, column at x = 485: CONTINUE 242, MAIN MENU 293,
  HANGAR 330, RESTART 367, OPTIONS 404, CONTROLS 441, SAVE+QUIT 478, EXPORT SAVE 515,
  IMPORT SAVE 552 (`frame_pause` in the session scratchpad, layout `assets/ui/escape_menu.xml`).
- Pixel comparisons: the hangar frame of `menu_hangar.txt` has exactly two states across builds
  and runs (`compare -metric AE`): identical, or ~3228 sub-1 %-intensity differences in the
  top-left 461x122 region (a blink or animation phase). A new build is fine when its frame
  matches either of the two reference frames; rerun before blaming a change.
- Controller cursor: starts at (640, 360), moves at up to 900 px/s (`SwitchInput.CURSOR_SPEED`)
  scaled by the stick deflection beyond the 0.2 dead zone; `stick -0.5 0.5` for 600 ms lands near
  (400, 120). The pointer is drawn only after pad input and hidden by the next touch.
- Verified 2026-10-20 on the desktop build with the Steam `ftl.dat`: both scripts pass, run saves
  (`run-save.xml`, `continue.sav`) are written.
- A replay can run from its own directory: the binary reads `romfs/` and `sdmc/` relative to the
  working directory, so copy the binary and `romfs/` to a scratch directory, give it its own
  `sdmc/switch/wormhole/ProjectWormhole/` (`ftl-path.txt` with the ftl.dat path, `mods/`), and a
  concurrent build or another session's `log.txt` is left alone. The first START click at 6000 ms
  sometimes lands before the hangar has loaded (the frame is then the hangar): use 8000 ms.

## Crashes on the desktop build

`/usr/bin/gdb` works (`/usr/local/bin/gdb` is a broken pwndbg wrapper); WSL's `core_pattern`
pipes cores away, so run the scenario under gdb instead:

```
WORMHOLE_SCRIPT=<repo>/tests/desktop/scripts/ambush_fight.txt timeout -s INT 100 \
  /usr/bin/gdb -batch -ex run -ex bt --args ./build-desktop/WormholeNX > gdb.log 2>&1
```

A backtrace that lands in `clearCurrentException(frame=<garbage>)` below a `label_N` landing pad
means a `longjmp` into a dead frame: an exception frame leaked from a method that returned inside
a `try` (see `docs/RUNTIME_GAPS.md`). To find such methods, scan the generated C++ for a
`return` between `pushExceptionFrame` and the matching `popExceptionFrame(s)` (a short Python
state machine per function; 2026-10-20: only `kotlin.ranges.RangesKt.random(IntRange, Random)`).
Replay `ambush_fight.txt` at least three times after touching exception or GC code: the crash it
produced was timing-dependent (2 of 5 runs).

## Real hardware (Switch 1, Atmosphère, application mode)

Reported by the user on 2026-10-20 with the first NRO (commit `f09617a`): the game boots to the
main menu and into a run, the sticks work, but "the game is slow", no cursor is drawn for the
controller, and `log.txt` fills with `stream: source not PLAYING (4116) - rescuing with play()`
every ~1.1 s once in a run. That warning comes from `OpenALStreamPlayer.update`, which is called
from the game loop and refills three 0.46 s music buffers: the source only runs dry when the
loop stalls for longer than the queued audio, i.e. frame stalls of more than a second. The
missing cursor was a missing feature (`Cursor` is a stub, nothing drew `padCursorVisible`) and is
drawn since the `drawPadCursor` change; the stalls are measured, not guessed, by the `perf:`
line (see `docs/ARCHITECTURE.md`, GC knobs) that the next NRO writes to `log.txt` every 5 s.

For every Switch run, ask for `sdmc:/switch/wormhole/log.txt` and read the `perf:` lines: worst
frame time against GC runs / worst GC time tells whether the collector is the stall; heap MiB and
live objects tell how far the heap is from `GC_HEAP_THRESHOLD` (collect-on-every-allocation).

Second run (commit `124f14c`, first build with `perf:` lines), what the log showed:

| Phase | Frames | Reading |
|---|---|---|
| menu then hangar | 12 fps avg, one frame of 13.1 s | a 13 s load (hangar) before any GC |
| START, first beacon | 0.5 to 5.6 fps, frames of 1.3 to 2.3 s, one GC of 67 ms | loading, not the GC |
| in flight, quiet | 19 to 25 fps, avg 40 to 52 ms, max 42 to 166 ms | steady per-frame cost |
| one frame of 23.2 s | 453 k allocs in the period, one GC of 135 ms | a load or save, not the GC |
| after a GC, for ~60 s | 0.6 to 2 fps, frames of 1.1 to 1.8 s, `gc 0 runs`, heap 138 → 61 MB, objects 1.26 M → 480 k, 6 to 19 k allocs per 5 s | the collection thread freeing the batch while the game thread fought it for `objectsLock` (fixed by the chunked erase patch) |

The music warnings line up with every stretch of frames above ~1.1 s.

Third run (commit `be63278`, chunked erase, io / draw counters):

| Phase | Reading |
|---|---|
| init | `game.init` 16.5 s with 85 reads / 3.1 MB / 111 ms of SD: CPU-bound (XML parsing, blueprints) |
| menu | 60 fps, 9 draws/frame |
| hangar load | one frame of 3.7 s, 77 reads / 1.7 MB / 74 ms: CPU-bound (PNG decoding in transpiled Java) |
| hangar | 25 fps, 288 draws, 243 KB uploads per frame |
| in flight, quiet | 23 to 25 fps, 42 ms, ~500 draws and 115 KB per frame, SD idle |
| in flight, text-heavy | 13.5 fps, 74 ms, 454 draws and 412 KB per frame |
| after each GC (123 ms), for ~90 s | 1 frame/s, `gc 0 runs`, objects fell at once (1.25 M → 305 k) but the heap only ~7 MB per 5 s: the collector's per-object `delete` on the game thread's core (fixed by pinning it to core 2) |

SD reads are never the stall (at most 160 ms per 5 s).

Fourth run (commit `dad46c5`, collector on core 2, phase split): the post-GC minute was still
there and the split explained it: in those stretches `update` went from 4 to 15 ms up to 150 to
800 ms, `render` to 600 to 850 ms, and the time *inside* the GL calls from ~10 ms to ~400 ms per
frame for the same ~500 draws. Everything that allocates stalled, so the contended resource was
the allocator's lock, not CPU time or the GPU. Fixed by sweeping on the game thread in slices
(`docs/RUNTIME_GAPS.md`); the `sweep` and `pending` fields show the drain. Normal flight with the
split: `update` 4 to 15 ms, `render` 36 to 41 ms of which ~10 ms inside GL calls, `swap` ~0.2 ms,
so the steady cost is the transpiled render code around the ~500 draws (vertex pushing, text,
per-image flush), to be profiled on the desktop Release build. The user also reports that
visual effects such as the solar flare drop the frame rate hard: capture a `perf:` line during
one (draws and `render` ms) before touching it.

Fifth run (NRO of 2026-10-21 00:38, game-thread sweep, 768 MiB heap threshold): the user reports
"almost no lag any more" on the console, and the log agrees: after each collection (117 to
123 ms) the following periods stay at 15 to 18 fps while `pending` drains at ~230 k objects per
5 s (`sweep` 3.2 ms/frame, so ~1.3 µs per object; a million objects take ~22 s). No period
below 8 fps outside loads. What remains, in order of impact:

| Cost | Reading |
|---|---|
| in flight | 52 to 67 ms per frame: `render` 41 to 48 ms (of which 11 to 12 ms inside GL calls for ~530 draws), `update` 5 to 20 ms, `sweep` 3.2 ms; text-heavy screens 75 ms |
| loads | hangar 4.4 s, START 4.3 s, beacon jump 1.9 s, each with under 150 ms of SD reads: CPU (PNG decoding, XML) |
| init | 9.1 s |

Tenth run (commit `4f64984`, NRO of 2026-10-21 20:31: texture atlases, colour fills and text in
the image batch): init 8.1 s; menu 58 fps; hangar 53 to 58 fps with 20 draws per frame (49 fps
and 163 to 207 draws before); in flight 39 to 48 fps, `render` 10.8 to 17.9 ms of which 0.3 to
1.0 ms inside GL calls, 17 to 46 draws per frame (26 to 34 fps, 22 to 28 ms, 370 to 505 draws
and 6 to 8 ms of GL before); a text-heavy screen later in the run at 65 draws and 52 to 57 fps.
Draw calls are no longer a cost: the ~12 ms of `render` that remain are transpiled game code
(quad pushing, text layout, UI logic), to be profiled on the desktop Release build. Hitches
left: the collection itself, 116 to 124 ms every ~20 s (`GC_MEM_THRESHOLD` 64 MiB reached, 1.1
to 1.6 M live objects to mark), and 225 to 770 ms frames that coincide with bursts of SD reads
(344 KB to 1.4 MB in the period: a beacon jump or an event loading a ship's images and events).
The music warnings (`unqueue got 0`, `source not PLAYING`) follow those long frames.

Load instrumentation and loading screen (2026-10-21, after the tenth run): `perf: slow frame`
lines on the desktop replays (machine shared with other builds, so absolute times are inflated;
the proportions hold): entering the hangar is 16 XML files (734 ms Release, 2.5 to 3.3 s Debug)
plus 39 images (120 to 280 ms); starting a run is 161 images (212 ms Release) plus the music
priming (50 to 80 ms Release, 230 to 240 ms Debug); the trap-beacon event 29 images and a music
start; `perf: init loads` is 55 XML files (7.6 s Debug) and 14 images (0.27 s). XML parsing is
the load cost now, not images. The loading screen (`PlatformSpecific.showLoading`) was checked
on `WORMHOLE_DUMP_LOADING=1` dumps: the start-up frame is the label alone on black, the hangar,
START and CONTINUE frames show the previous screen with the label bottom right; all other frames
unchanged (hangar in reference state A plus the two rasteriser pixels, menus identical). Replaying
in a bare directory (no `ftl-path.txt`) found that a missing `ftl.dat` crashed in
`FTLFinder.findSteam` on the runtime's null `user.home`; fixed.

Controller disconnects with big mods (2026-10-22, FTL_Complete_Remaster + Hyperspace, Joy-Cons
attached): the console disconnected the Joy-Cons and showed its "wireless controllers can't be
used in airplane mode" dialog at the end of the hangar load, then reconnected them. The `pad:`
lines placed it exactly: `connected=0` right after the 8.2 s hangar frame that held a single
3.3 s collection, then a 1.9 s frame (the dialog) and `connected=1`. The 6.7 s run start that
followed read files all along (so `loadingTick` answered the applet loop) and did not
disconnect. Fixed with the applet watchdog thread (`docs/ARCHITECTURE.md`); on Ryujinx it
answered the system 59 times during the 18.5 s init, logged as one `applet:` line, menu
unchanged. To confirm on the console: the same modded run, Joy-Cons attached.
Result on the console (same day): **not fixed**. The watchdog answered the system 12 times
during the 6.8 s hangar frame (1.9 s collection inside), and `pad: connected=0` followed anyway,
then a 3.6 s render stall (the dialog) and the reconnection; the run start (6 s, file reads, no
collection) again did not disconnect. So the applet loop was not the cause. Next build: the
watchdog samples the controller every 100 ms and logs the exact moment of the disconnect with
the GC phase (waiting for the other Java threads vs marking) and the load step, plus how long
each collection waited for the other threads.
Result (console, same day): the Joy-Cons dropped 4.45 s into the 9.5 s hangar frame, **during
the mark/sweep of a 4.7 s collection** (its wait for the other threads was under 100 ms), and
came back 4.5 s later while it was still running; a second drop at t=41 s happened outside any
collection or load, just after the 7.3 s run start. That first collection is the anomaly: the
later ones take ~250 ms on the console with more live objects, and on the desktop Release build
with the same two mods (copies under the session scratchpad) the only collection of the combat
replay took 170 ms for 1.9 M objects; the desktop hangar replay triggers none. Next console run
logs the collection's split (`gc: … ms = wait, roots, classes, statics, stacks, deep chains,
collect`) to find the slow step.
Next console run (build `g1d94571-dirty`): the hangar collection took only 138 ms, and the
Joy-Cons still dropped, 6.3 s into the 7 s hangar frame, **outside any collection, during an
image decode**, and did not come back. So neither the applet loop nor the collection is the
cause; the one constant over five logs is the modded hangar frame (40 images, 2.1 to 4.8 s of
decoding with FTL_Complete_Remaster's art, while the run start's 162 images take ~0.3 s). The
next build logs the process memory at the disconnect and in every `perf:` line. The same log
ended without "Exit requested by the system": quitting hung in `appletMainLoop()` (see
`docs/ARCHITECTURE.md`, applet loop) and the system killed the process, leaving the controllers
disconnected in the HOME menu (user report); fixed, with a `Shutdown complete` line to check.
Next console log (still build `g1d94571-dirty`: the 16:13 NRO had not been copied): two drops,
both *after* the long frames (hangar 5.6 s, run start 6.3 s), outside any collection or load
step, while the game thread was blocked in the applet loop (`swap` 18 ms/frame on average in
that period): the focus may leave before the controllers drop. The watchdog was then blocked on
the applet-loop mutex too, so its timestamps were late; it now only try-locks, and the timeline
records focus changes (`applet: FOCUS LOST` / `focus regained`). The user reported no stuck
controllers after quitting this time, with the old build: that exit hang was a race, fixed in
`g051d5c5`.
Run with `gd44c395`: the exit is clean (`Shutdown complete`); the controllers seen dead in the
HOME menu had dropped during the game (t≈77 s, during the run start's load) and never came back.
No focus change was recorded around either drop, and malloc held 545 of 3185 MiB: neither a
system dialog taking the focus first nor memory pressure. Both drops sit inside multi-second
frames (end of the 5.6 s hangar frame, middle of the run start). The hangar frame's render phase
takes 3070 ms on the console against 56 ms on the desktop with the same mods, of which images
(decode + upload) are 131 ms: next build times texture uploads and draws per slow frame.
Run with `g14383bb`: the hangar frame's 3.2 s of render hold 31 ms of texture uploads (43, 12 MB),
0 ms of draws, 108 ms of image loads and a 140 ms collection, so the time is game code; the
Joy-Cons dropped again near its end and at the run start, and came back (user: "functional
afterwards"). The log ends with `Shutdown complete` after the in-game QUIT, which exits with code
0 on the desktop; the user still sees an unclean exit on the console, after our shutdown ran.
Next build samples the game thread's Java stack during slow frames (`profile:` lines).

Run of 2026-10-22, build `g097b79e` (slow-frame profiler), both large mods, Joy-Cons attached:
the hangar frame took 7.4 s and the START frame 7.3 s, and 28 of 50 then 22 of 39 profile
samples were in `ZipFile$ZipFileInputStream.read` under `kotlin.io.copyTo`: the Clearwing
runtime's `ZipFile` read the mods one byte per native call. Replaced in `jdk-extras` (block reads,
entry map). Desktop `strace` of the menu → hangar replay with both mods: 28 566 `read` calls, of
which 22 908 single bytes, before; 6 181 and 1 100 after; menu and hangar dumps identical. The
console run still showed the airplane-mode controller dialog and the error popup on exit, which
returns to the HOME menu instead of the Homebrew Menu (the process died after `Shutdown
complete`). Ryujinx exits cleanly with `quit-after.txt` (all three `exit:` lines, no guest
error); the next console log says how far the exit gets and logs a crash with its address.
Next run (build `g0189837`): no controller dialog any more between loads; the exit still ends
with the error popup, after `exit: libnx closes its services next` and with no `crash:` line, so
the failure is in libnx's own teardown (window, fs, hid, applet, sm) or after it. The following
build splits that teardown with two more markers around the default window.
Next run (build `g45410de`): the window closes fine (`exit: window closed` logged), so the
failure is in the unmount, the service exits or the return to hbloader. Ryujinx with the same
three mods: 4 threads created, none running at exit, but the three mod zips still open on the SD
card at the unmount; the next build closes them first (the user had suspected the SD unmount).
Next run (build `g1229ab5`): the zips were closed and no thread ran at exit, but the error popup
still appeared and the whole application closed, Homebrew Menu included, which points at
hbloader failing to unmap this NRO or to reload the menu (its own `2347-xxxx` errors). Ryujinx
runs without hbloader; the next build logs the image and heap memory regions at exit. Two of
seven Ryujinx exit tests froze right after `test: quit-after time reached` with no stall line,
the emulator itself apparently stopped; open.
The user's `atmosphere/crash_reports` (2026-10-25) settled the exit: every recent report is
`hbloader` / `2168-0002` (data abort) at `nx-hbmenu + 0x23afc`, hbmenu writing a 1280x720 buffer
into its fresh heap. hbloader had unmapped this NRO fine; the heap still held the stack of
Clearwing's GC thread, exited but never joined, so its stack mirror stayed mapped and the pages
behind it inaccessible. Ryujinx confirms one such thread (`execute_native_thread_routine`); the
exit now closes it (`exit: … 1 exited unjoined (closed now)`). Confirmed by the user on
2026-10-26 with build `gb1670d6`: the game quits cleanly back to the Homebrew Menu. The airplane-mode
controller dialog between loads had already stopped with the block-reading `ZipFile` (`g0189837`).

## Desktop Release profile (perf, 2026-10-21)

`perf record -F 999` on the combat replay, `build-desktop-release` (x86). Two caveats: under
WSLg, OpenGL is Mesa's llvmpipe, so 57 % of the samples are LLVM-JIT'd software rasterization
and 21 % `libgallium`; only 13.5 % are in `WormholeNX` itself, and that slice is the one that
transfers to the Switch. And this `perf` build lacks libelf, so `--sort symbol` prints raw
addresses: symbolize with `perf script -F ip,dso`, the `MMAP2` event of the binary, `readelf
-lW` and `nm -n` (script kept in the session scratchpad, easy to redo). Inside the binary:

| share | what |
|---|---|
| 10.8 % | `ankerl::unordered_dense` insert: `objects->emplace` on every allocation (the set holds 1 to 1.7 M entries with the pending objects) |
| 7.9 % | `createStringLiteral`: a mutex and a `tryFinally` (setjmp) per string literal use; Kotlin's `checkNotNullParameter` calls it on nearly every public call |
| ~13 % | GC: `wormholeSweepPending`, the collection thread's finalizer loop, `runGC`, `gcAllocObject` |
| ~14 % | the image vertex path: `ByteBuffer.putFloat` (two overloads), `BulkRenderer.getData`, `pushVert`, `ByteBuffer.ix`, `nextPutIndex`, `checkSize`, matrix getters: 48 `putFloat` calls per image through the transpiled `ByteBuffer` |
| ~5.5 % | jorbis Vorbis decoding of the music, on the game thread (`OpenALStreamPlayer.update`) |
| 3.6 % | `isInstance` (casts, `instanceof`, catch matching) |

Done since: the lock-free per-thread literal cache and the one-`memcpy` image push
(`BulkRenderer.floatWriter`, `NativeFloatWriter`); on the Switch (seventh run) `render` went
from 37 to 48 ms down to 35 to 38 ms per frame, 18 to 20 fps. Then the GL call diet
(`docs/PORTING_NOTES.md`: texture filter cache fixed, attribute pointers recorded once, UV
matrix in one write, screen transform uploaded once per programme, vertex ring with
`glBufferSubData`, binding caches in the shims): desktop Release in flight `render` 6.9 to
8.4 ms against 10 to 14 ms before, every scenario unchanged, hangar frame in one of its two
reference states. On the Switch (eighth run): hangar 38 to 44 fps (25 before), in flight `render`
29 to 38 ms (35 to 48 before), 22 to 25 fps in quiet stretches; the time inside the draw calls
themselves did not move (~10 ms for ~470 draws, ~21 µs per draw in the driver). Hence the next
step, batching consecutive same-texture images into one draw (`docs/PORTING_NOTES.md`): pixel
identical, but on the desktop combat replay it only took the in-flight draw count from ~562 to
~496, because FTL keeps nearly every sprite in its own PNG, hence its own texture, and interleaves
them. The texture atlas came next (`docs/PORTING_NOTES.md`, `TextureAtlas.kt`): images up to
512×512 px worth of area packed into shared 2048 px textures with replicated-edge gutters, pixel
identical on the hangar frame (reference state A), crew and UI checked by eye on the fight
frames. On the desktop Release combat replay it only took the in-flight draw count from ~505 to
~445, `render` unchanged (6.4 to 6.8 ms, llvmpipe-bound): the remaining draws are not texture
switches but the interleaving in `Graphics` — every `fillRect` / `drawLine` outside
`drawBatched` is its own draw and flushes the pending image batch first, and every `drawString`
is a draw on the font's texture. So colour fills, text and window tiles now ride the image
batch (`docs/PORTING_NOTES.md`, `Graphics.fillRect` / `drawCustomQuads` / `imageBatch`): fills
are quads of a white texel every atlas reserves, the Latin glyph sheets are atlas cells. Desktop
Release combat replay: **23 to 33 draws per frame** (from ~445), `render` 4.1 to 4.5 ms (from
6.4 to 6.8), time inside GL calls 0.8 to 1.1 ms (from 2.1 to 2.4). Main menu, menu-after-save
and cursor-hidden frames identical to the atlas build's; the hangar frame matches reference B
except two pixels off by one in one channel at (1262, 606) and (1264, 606) — rasteriser
rounding of a fill now drawn as the image stream's triangles — and the combat frames (crew,
"MISS" paired text, shields, target panel) checked by eye. Left: music decoding with
stb_vorbis natively or on another thread; fewer allocations in flight (200 k per 5 s); the
render time that remains is the transpiled game code, not GL.

Replays are sensitive to machine load: with another process pinning a core, the Debug build ran
the hangar at 12 fps, loaded it after the scripted START click, and the Save + Quit scenario
silently stayed in the hangar. Check `uptime` before trusting a failed replay, and rerun it on
the Release binary.

## Desktop Release A/B: Clearwing value checks on vs off (2026-10-21)

Same combat replay, fresh state, two runs each, x86 host, `-DCMAKE_BUILD_TYPE=Release`
(`build-desktop-release` vs `build-desktop-release-nochecks`, `WORMHOLE_RUNTIME_CHECKS=ON|OFF`):

| | checks on | checks off |
|---|---|---|
| `game.init` | 1.6 s (2.8 s on the first, cold run) | 1.6 s |
| in flight (t = 25 to 45 s), `update` | 2.0 to 4.6 ms | 2.6 to 4.6 ms |
| in flight, `render` | 8.4 to 15.6 ms | 9.1 to 11.9 ms |
| binary | 29.4 MB | 27.4 MB |

No measurable gain on x86: the checks are well-predicted branches there. The scenario's random
events make single runs differ by more than the option does (run 1 vs run 2 with checks on).
Same result on the Switch (sixth run, 2026-10-21, both NROs, same scenario): init 8.4 s vs
8.2 s, hangar 3.5 s both, in flight `render` 37 to 48 ms vs 33 to 47 ms, 15 to 21 fps either
way. The checks stay on. The native PNG decoder cut the START load from 4.3 s to 2.0 s and the
hangar from 4.4 s to 3.5 s on the Switch (the desktop Release hangar load is 0.5 to 0.8 s), so
the remaining load time is not image decoding.

## Manual checks still open

- Controller cursor on the Switch: confirmed by the user on 2026-10-20 (left stick, A to click).
  Touch input on the Switch not reported yet; both in Ryujinx (no controller configured there).
- Frame stalls / music stutter on the Switch: collect the `perf:` lines in a run, then decide
  between GC thresholds, allocation hot spots or something else.
- Save + Quit / CONTINUE across launches: verified on the desktop build (`save_quit.txt` then
  `continue_run.txt`) and confirmed by the user on the Switch (2026-10-21). `continue.sav` read
  by FTL 1.6.14 PC: not tried.
- Mods: the loading path (`ProjectWormhole/mods/order.txt`, directory and `.ftl` zip, plain
  append and `mod:findName`/`mod:setValue`) is covered by `ModLoadingTest` in `:engine:test`;
  a real mod on the Switch is not tried yet. Docked mode; sleep/wake; second launch: Switch only.
- No-audio start: `OpenALStreamPlayer` is silent on source `-1`, so a failed `alcOpenDevice`
  (seen on the desktop when WSLg's PulseAudio was briefly away) only logs `Sound initialisation
  failure` and the game runs without sound; `ALSOFT_DRIVERS=nonexistent` forces that path for a
  replay. Not yet exercised on the Switch.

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

Facts the scripts rely on (1280x720 logical coordinates):

- Main menu NEW GAME at (1095, 305); hangar START at (1185, 50) with NORMAL preselected.
  **Only from a fresh state**: a saved run adds CONTINUE at the top of the menu and shifts
  NEW GAME to (1095, 367), so the same click resumes the old run instead. Delete
  `sdmc/switch/wormhole/ProjectWormhole/{run-save.xml,continue.sav}` before every replay (the
  profile may stay).
- Dialogue options are chosen with the number keys (`key 49 1`); the game keeps running after a
  dialogue closes, and Space (`key 32 space`) toggles pause.
- Debug console: backtick (`key 96`) opens/closes it; `event` + Enter prompts `EVENT>`, an exact
  event id + Enter runs it; `TRAP_BEACON` spawns a hostile pirate at once. Mouse input is blocked
  while the console is open.
- Touch-UI autofire: tap AUTOFIRE (860, 657), tap the weapons to toggle them, tap AUTOFIRE again;
  targeting is "tap weapon, tap enemy room, tap again to confirm".
- Controller cursor: starts at (640, 360), moves at up to 900 px/s (`SwitchInput.CURSOR_SPEED`)
  scaled by the stick deflection beyond the 0.2 dead zone; `stick -0.5 0.5` for 600 ms lands near
  (400, 120). The pointer is drawn only after pad input and hidden by the next touch.
- Verified 2026-10-20 on the desktop build with the Steam `ftl.dat`: both scripts pass, run saves
  (`run-save.xml`, `continue.sav`) are written.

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

SD reads are never the stall (at most 160 ms per 5 s). What the next log's fields must settle:
the split `update` / `render` / `swap` and `gl ... in N ms` tell whether the steady 42 ms is game
logic, the ~500 `glBufferData` + draw calls, or the display; the post-GC minute must be gone.

## Manual checks still open

- Controller cursor on the Switch: confirmed by the user on 2026-10-20 (left stick, A to click).
  Touch input on the Switch not reported yet; both in Ryujinx (no controller configured there).
- Frame stalls / music stutter on the Switch: collect the `perf:` lines in a run, then decide
  between GC thresholds, allocation hot spots or something else.
- Save + Quit / CONTINUE across launches on the Switch build; `continue.sav` read by FTL 1.6.14 PC.
- Mods from `sdmc:/switch/wormhole/mods/`; docked mode; sleep/wake; second launch.
- No-audio start: when `alcOpenDevice` fails the engine dies in `RealSoundManager` (upstream's
  `OpenALStreamPlayer(-1)` throws). Seen on the desktop when WSLg's PulseAudio was briefly
  unavailable (ALSA "cannot find card '0'"); a replay that logs `Sound initialisation failure`
  tested nothing, rerun it. Decide later whether the Switch build should survive without sound.

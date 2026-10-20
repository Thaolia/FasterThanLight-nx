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

Facts the scripts rely on (1280x720 logical coordinates):

- Main menu NEW GAME at (1095, 305); hangar START at (1185, 50) with NORMAL preselected.
- Dialogue options are chosen with the number keys (`key 49 1`); the game keeps running after a
  dialogue closes, and Space (`key 32 space`) toggles pause.
- Debug console: backtick (`key 96`) opens/closes it; `event` + Enter prompts `EVENT>`, an exact
  event id + Enter runs it; `TRAP_BEACON` spawns a hostile pirate at once. Mouse input is blocked
  while the console is open.
- Touch-UI autofire: tap AUTOFIRE (860, 657), tap the weapons to toggle them, tap AUTOFIRE again;
  targeting is "tap weapon, tap enemy room, tap again to confirm".
- Verified 2026-10-20 on the desktop build with the Steam `ftl.dat`: both scripts pass, run saves
  (`run-save.xml`, `continue.sav`) are written.

## Manual checks still open

- Touch and controller input in Ryujinx / on a Switch (the NRO reaches the main menu in Ryujinx).
- Save + Quit / CONTINUE across launches on the Switch build; `continue.sav` read by FTL 1.6.14 PC.
- Mods from `sdmc:/switch/wormhole/mods/`; docked mode; sleep/wake; second launch.

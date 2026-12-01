# FasterThanLight NX — install guide

Nintendo Switch homebrew port of [Project Wormhole](https://gitlab.com/znixian/xftl), the
open-source reimplementation of the **FTL: Faster Than Light** engine.
Source code: <https://github.com/Thaolia/FasterThanLight-nx>. Version française : `LISEZMOI.md`.

**No game data is included: you need your own copy of FTL: Faster Than Light** (the `ftl.dat`
file of the PC/Mac/Linux version from any store, game version 1.6 or later). FTL is © Subset Games;
this project is not affiliated with or endorsed by them.

## Requirements

- A Nintendo Switch 1 running custom firmware (Atmosphère) and the Homebrew Menu.
- Your own `ftl.dat`: `<FTL install folder>/data/ftl.dat` on Windows and Linux
  (Steam: right click FTL → Manage → Browse local files), `FTL.app/Contents/Resources/ftl.dat` on macOS.

## Install

1. Unzip this archive at the **root** of the SD card. It creates
   `switch/wormhole/FasterThanLight-nx.nro`.
2. Copy your `ftl.dat` into the same folder: `sdmc:/switch/wormhole/ftl.dat`.
3. Start the game in **application mode**: hold **R** while launching any game from the HOME
   menu, then pick *FasterThanLight NX* in the Homebrew Menu. The album (applet mode) does not give
   the game enough memory: launched from there, it shows a red screen for a few seconds and quits.

Updating: replace the `.nro`; saves and settings stay in `sdmc:/switch/wormhole/`.

## Controls

- Touch screen: tap = left click, long press = right click, two fingers = mouse wheel.
- Controller: left stick moves the cursor, **A** = left click, **B** = right click,
  **X** = pause (space), **Y** = enter, D-pad = arrows, **L/R** and right stick = wheel,
  **+** = escape (menu), **−** = tab.
- `sdmc:/switch/wormhole/controls.ini` (written on first launch, with comments) changes the cursor
  speed, the dead zone and what each button does; delete it to restore the defaults.

## Files on the SD card

| Path under `sdmc:/switch/wormhole/` | Content |
|---|---|
| `ftl.dat` | your game data (required) |
| `ProjectWormhole/` | profile, saved run, `continue.sav` |
| `ProjectWormhole/mods/` | Slipstream `.ftl` mods, loaded in the order listed in `order.txt` |
| `log.txt` | log of the last session: attach it to any bug report |

## Known limits

- "LOADING..." pauses when the game starts and on beacon jumps: the console loads synchronously.
- Short hitches can happen every ~20 s (memory collection).

## Licence and credits

GNU GPL v2.0 or later (see `LICENSE`). Engine: Project Wormhole by Campbell Suter (ZNix) and
contributors; Android port: Pocket Wormhole; Switch port built with Clearwing VM, devkitPro and
libnx. Full list of third-party components in `NOTICE.md` of the source repository.

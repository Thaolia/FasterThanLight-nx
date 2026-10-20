# Wormhole NX — FTL: Faster Than Light en homebrew Nintendo Switch

Portage homebrew (NRO) pour Nintendo Switch 1 de [Project Wormhole](https://gitlab.com/znixian/xftl),
la réimplémentation « clean-room » du moteur de **FTL: Faster Than Light** par Campbell Suter (ZNix)
et ses contributeurs, à partir du port Android [Pocket Wormhole](https://github.com/adamkulik/pocket-wormhole).
Le moteur charge tous les assets du jeu depuis votre propre `ftl.dat`.

**Aucun asset de FTL n'est inclus. Vous devez posséder le jeu.** FTL: Faster Than Light est © Subset
Games ; ce projet n'est ni affilié ni approuvé par eux.

## État d'avancement

| Phase | État |
|---|---|
| 0. Chaîne d'outils (devkitA64, libnx, mesa, openal-soft, libffi, Clearwing) | fait |
| 1. « Hello Switch » : Kotlin → Clearwing VM → C++ → NRO, contexte GL 4.3 core, tactile/manette, E/S sdmc | fait |
| 2. Moteur extrait dans un module JVM pur `engine/` | fait |
| 3. Trous du runtime (`java.nio.file`, `RandomAccessFile`, parseur SAX…) + transpilation complète sur desktop | **le menu principal s'affiche sur le build desktop avec le `ftl.dat` Steam (son compris) ; hangar/combat pas encore vérifiés** |
| 4. Couche plateforme Switch (EGL/GL, OpenAL, tactile + curseur manette, swkbd, romfs) | **le NRO démarre jusqu'au menu principal dans Ryujinx 1.1.1375 (portable, ~43 fps) ; tactile/manette et console réelle pas encore vérifiés** |
| 5. Jouabilité complète, mods, export/import `continue.sav` | à faire |

## Comment ça marche

Le moteur est en Kotlin/JVM et la Switch n'a pas de JVM : le bytecode est transpilé en C++ par
[Clearwing VM](https://github.com/SwitchGDX/clearwing-vm) (la « VM » derrière SwitchGDX) puis compilé
avec devkitA64. Le pipeline est piloté par Gradle depuis le module `switch/` :

```
Sources Kotlin/Java ──► classes JVM ──► ProGuard (shrink seulement) ──► transpileur Clearwing ──► C++20
        ──► CMake (Switch.cmake devkitPro | SDL2 hôte) ──► WormholeNX.nro | ./WormholeNX
```

Détails dans [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) ; les API JDK absentes du runtime Clearwing
sont listées dans [docs/RUNTIME_GAPS.md](docs/RUNTIME_GAPS.md).

## Compilation

Prérequis (Linux / WSL2) :

- JDK 17 (`gradle.properties` fixe `org.gradle.java.home` ; adaptez le chemin à votre machine)
- devkitPro pacman avec `switch-dev switch-mesa switch-libdrm_nouveau switch-glad switch-openal-soft
  switch-sdl2 switch-zlib switch-zziplib dkp-toolchain-vars`, `DEVKITPRO=/opt/devkitpro`
  (openal-soft est bâti avec son backend SDL2, donc SDL2 est aussi lié sur la Switch)
- libffi cross-compilée pour la Switch dans `$DEVKITPRO/portlibs/switch` (voir docs/ARCHITECTURE.md)
- hôte : cmake ≥ 3.22, ninja, rsync, paquets de développement SDL2, zziplib, libffi (cible desktop)
- `wormhole.buildRoot` dans `gradle.properties` : emplacement du projet C++ transpilé et des builds
  CMake. À garder sur un système de fichiers local rapide (pas `/mnt/c` sous WSL2).

```
./gradlew :switch:nro          # shrink + transpile + CMake → <buildRoot>/WormholeNX/build-switch/WormholeNX.nro
./gradlew :switch:runDesktop   # même C++ compilé pour l'hôte avec SDL2, puis lancé
./gradlew :switch:deploy       # nxlink --server vers une Switch sur le NetLoader du Homebrew Menu
./gradlew :switch:ryujinx      # lance le NRO dans Ryujinx (ryujinxPath dans local.properties)
./gradlew :engine:test         # tests JVM contre le ftl.dat Steam (variable FTL_DAT pour le remplacer)
```

Le binaire desktop (`<buildRoot>/WormholeNX/build-desktop/WormholeNX`) lit `ftl.dat` dans
`sdmc/switch/wormhole/` à côté de lui (ou le chemin de `ProjectWormhole/ftl-path.txt`) ;
`WORMHOLE_DUMP_DIR=<dossier>` enregistre quelques images rendues en PPM pour vérifier sans écran, et
`WORMHOLE_SCRIPT=<fichier>` rejoue des clics et des touches minutés (voir docs/ARCHITECTURE.md).

Le port Android d'origine reste dans `app/` (activable avec `-PincludeAndroid=true`, nécessite un
SDK Android) ; son README est dans [docs/ANDROID_README.md](docs/ANDROID_README.md).

## Sur la Switch

Lancez le NRO en **mode application** (title override : maintenir R au lancement d'un jeu) — le
mode applet (album) ne laisse pas assez de mémoire au moteur. Copiez `ftl.dat` dans
`sdmc:/switch/wormhole/ftl.dat`. Sauvegardes, mods et journaux vivent sous `sdmc:/switch/wormhole/`.

Ryujinx : sa carte SD virtuelle est `%AppData%\Ryujinx\sdcard`, même disposition donc dans
`sdcard\switch\wormhole\ftl.dat` ; ouvrez le NRO par Fichier → Charger une application, ou
placez-le à côté de `ftl.dat` et lancez-le depuis le Homebrew Menu. Renseignez `ryujinxPath` dans
`local.properties` pour `./gradlew :switch:ryujinx`.

## Licence

GNU General Public License v2.0 ou (à votre choix) toute version ultérieure, comme Project Wormhole
et Pocket Wormhole. Les composants tiers sont listés dans [NOTICE.md](NOTICE.md).

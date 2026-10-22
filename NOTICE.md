# Notices & licenses

Pocket Wormhole is a native Android port of [Project Wormhole]
(https://gitlab.com/znixian/xftl), a clean-room reimplementation of the FTL
engine. This repository contains **no FTL game assets**. To play, you must
supply `ftl.dat` from your own legally-obtained copy of FTL: Faster Than
Light.

FTL: Faster Than Light is © Subset Games. This project is not affiliated
with, endorsed by, or connected to Subset Games in any way.

## This project

Copyright © the Pocket Wormhole contributors.
Licensed under the [GNU General Public License v2.0](LICENSE) or (at your
option) any later version, matching upstream Project Wormhole.

## Third-party components

| Component | Copyright | License |
|---|---|---|
| [Project Wormhole (xftl)](https://gitlab.com/znixian/xftl) | Campbell Suter (ZNix) and contributors | GPL-2.0 (or later, per upstream) |
| [Slipstream Mod Manager](https://github.com/Vhati/Slipstream-Mod-Manager) (partial, `net.vhati.*`) | Vhati and contributors | GPL-2.0 |
| [JOrbis / JOgg](http://www.jcraft.com/jorbis/) (`com.jcraft.*`, `libs/jorbis-core.jar`) | ymnk, JCraft,Inc. | LGPL-2.1 (modifications included with the source) |
| PNGDecoder (`org.newdawn.slick.opengl.PNGDecoder`) | 2008-2010 Matthias Mann | BSD-3-clause |
| [JDOM 2](https://github.com/hunterhacker/jdom) | JDOM authors | JDOM license (Apache-style) |
| [SLF4J](https://www.slf4j.org/) | QOS.ch | MIT |
| [Jackson](https://github.com/FasterXML/jackson) | FasterXML | Apache-2.0 |
| [JetBrains Annotations](https://github.com/JetBrains/java-annotations) | JetBrains | Apache-2.0 |
| Roboto font (baked for the ship editor) | Google | Apache-2.0 |
| Android, JDK | Google / OpenJDK contributors | Android SDK & OpenJDK licenses |

`libs/jorbis-core.jar` is JOrbis 0.0.17 repackaged (JOgg + JOrbis without the
engine's patched `VorbisFile`, which is compiled from source in-tree).

The Android port layer (`com.pocketwormhole.android.*`, `org.lwjgl.*` shims)
is original code written for this port, licensed under the same GPL-2.0
(or later) terms as the rest of the project.

## Translations

The `l10n/` tooling builds a translation mod from a community translation of FTL that the user supplies.
No translation text is part of this repository, and the translators keep their rights on their work:
do not redistribute a built `translate_<lang>.ftl` without their agreement.

## Nintendo Switch port (Wormhole NX)

| Component | Copyright | License |
|---|---|---|
| [Clearwing VM](https://github.com/SwitchGDX/clearwing-vm) (Java → C++ transpiler and its `java.*` runtime, bundled into the build output) | TheLogicMaster / SwitchGDX contributors | GPL-2.0 |
| [SwitchGDX](https://github.com/SwitchGDX/switch-gdx) — the Gradle/CMake pipeline and the EGL/HID integration in `switch/` follow its design | TheLogicMaster | GPL-2.0 |
| [glad](https://github.com/Dav1dde/glad) 0.1.36 generated OpenGL loader (`switch/src/main/cpp/glad`, desktop build) | David Herberth | MIT (generator); generated code public domain / MIT |
| `KHR/khrplatform.h` | The Khronos Group | MIT |
| [devkitPro](https://devkitpro.org/) devkitA64, [libnx](https://github.com/switchbrew/libnx), switch-tools, CMake platform files | devkitPro / switchbrew | ISC / zlib |
| mesa (nouveau) + EGL for the Switch, `switch-glad` | Mesa contributors / devkitPro | MIT |
| [OpenAL Soft](https://openal-soft.org/) (`switch-openal-soft`) | kcat | LGPL-2.1 |
| [libffi](https://github.com/libffi/libffi) 3.8.0 (reflection in the Clearwing runtime) | Anthony Green and contributors | MIT |
| zlib, [zziplib](https://github.com/gdraheim/zziplib) | Jean-loup Gailly & Mark Adler / Guido Draheim | zlib / LGPL-2.1 or MPL-1.1 |
| [ProGuard](https://github.com/Guardsquare/proguard) (build-time shrinker only, nothing of it ships) | Guardsquare | GPL-2.0 |

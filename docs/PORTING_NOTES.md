# Porting notes — changes relative to upstream Pocket Wormhole

Keep this list current: it is the checklist for syncing with `upstream`
(https://github.com/adamkulik/pocket-wormhole).

## Repository layout

- `README.md` replaced by the Switch port README; the upstream Android README moved to
  `docs/ANDROID_README.md`. `README.fr.md` added.
- `settings.gradle.kts`: `:app` is included only with `-PincludeAndroid=true`; `:switch` added;
  JitPack repository added for the Clearwing transpiler.
- Root `build.gradle.kts`: Android plugin declarations moved into `app/build.gradle.kts`
  (`com.android.application 8.2.2`, `org.jetbrains.kotlin.android 1.9.10`) so a Switch-only checkout
  never resolves the Android Gradle plugin; root declares `org.jetbrains.kotlin.jvm 1.9.10 apply false`.
- `gradle.properties`: `org.gradle.java.home` points at the Linux JDK 17; `wormhole.buildRoot` added.
- `NOTICE.md`: Switch port components appended.

## Engine extraction (Phase 2)

- `app/src/main/java/{xyz,net,org/newdawn,org/jdom2,com/jcraft}` → `engine/src/main/java`;
  `app/src/main/assets/resources/*` → `engine/src/main/resources/*` (classpath root, as upstream
  xftl); `app/libs/jorbis-core.jar` → `engine/libs/`. `app/build.gradle.kts` depends on
  `project(":engine")` and stages the engine resources back under `assets/resources/` with a Copy
  task (`stageEngineAssets`). Engine dependencies (jdom2, jorbis, annotations, slf4j-api) moved to
  `engine/build.gradle.kts`; Jackson dropped (`net/vhati/modmanager/json/**` excluded from the
  source set, nothing else referenced it).
- `engine` compiles against the real LWJGL 3.3.2 API (`compileOnly`); each platform ships its own
  `org.lwjgl.*` implementation (Android: the GLES30/SoftAL shims left in `app/`; Switch: natives).
- Kotlin/javac flags `-Xlambdas=class -Xsam-conversions=class -Xstring-concat=inline` /
  `-XDstringConcat=inline` (Clearwing bytecode constraints).

## Engine source patches

| File | Change | Why |
|---|---|---|
| `xyz/znix/xftl/sys/PlatformSpecific.kt` | `sealed interface` with a hard-coded `AndroidPlatform` → `abstract class` with `PlatformSpecific.install(platform)` and a `lateinit` `INSTANCE` (still a static field for the Java callers). `AndroidPlatform` moved to `app/.../AndroidPlatform.kt`. | one engine, several platforms |
| `xyz/znix/xftl/sys/XmlParsers.kt` (new) | `XmlParsers.builder()` replaces the 17 `com.pocketwormhole.android.SafeXML.builder()` call sites (13 files, engine + Slipstream); `XmlParsers.readerFactory` lets a platform plug a non-JAXP SAX reader. `app/.../SafeXML.java` deleted. | the Switch has no JAXP parser |
| `org/newdawn/slick/opengl/ImageDataFactory.java` | returns the decoder from a pluggable `Provider`; default `PNGImageData` (new, pure Java, PNGDecoder path of the former `AndroidImageData`). `AndroidImageData` moved to `app/` and installed by `MainActivity`. | no `android.graphics` in the engine |
| `org/newdawn/slick/util/Log.java` | logcat-only facade → pluggable `Log.Sink` (default: standard streams) + `isDebugEnabled()` flag; `app/.../AndroidLogSink.kt` routes to logcat. | no `android.util.Log` in the engine |
| `xyz/znix/xftl/game/SoundManager.kt`, `xyz/znix/xftl/sys/OpenALStreamPlayer.java` | fully-qualified `android.util.Log.*` calls → `org.newdawn.slick.util.Log.*`; `SoftAL.isDumping()` → `Log.isDebugEnabled()`. | same |
| `com/pocketwormhole/android/MainActivity.kt` | installs `AndroidPlatform`, the image provider, the log sink (+ debug flag from `SoftAL.isDumping()`); `AndroidPlatform.saveTransfer` wiring updated. | follows the above |

Planned engine patches (Phase 3), each to be recorded here when made:

- `String.isBlank()` / `strip()` (5 files) → `trim().isEmpty()` / `trim()` (missing in Clearwing).
- `String.format("%n")` (3 sites) → `"\n"` (Clearwing's Formatter has no `%n`).
- `devutil` debug console: reflective command registration behind `supportsDebugConsole`.
- `java.util.stream` call sites: served by a minimal `jdk-extras` stream implementation.

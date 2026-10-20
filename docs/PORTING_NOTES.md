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

## Engine sources

No engine source has been modified yet (Phase 1). Planned engine patches (Phase 2/3), each to be
recorded here with file and reason:

- `xyz.znix.xftl.sys.PlatformSpecific`: `sealed interface` → `interface` with an installable
  `INSTANCE`, Switch implementation in `switch/`.
- `com.pocketwormhole.android.SafeXML.builder()` call sites (17) → engine-level `XmlParsers` delegate.
- `String.isBlank()` / `strip()` (5 files) → `trim().isEmpty()` / `trim()` (missing in Clearwing).
- `String.format("%n")` (3 sites) → `"\n"` (Clearwing's Formatter has no `%n`).
- `devutil` debug console: reflective command registration behind `supportsDebugConsole`.
- `java.util.stream` call sites: served by a minimal `jdk-extras` stream implementation.

# Clearwing runtime gaps (v3.1.3) relevant to the engine

Verified against `runtime/src` of https://github.com/SwitchGDX/clearwing-vm at tag v3.1.3 and against
the transpiler's behaviour. A call to a method the runtime does not declare is a **hard transpile
error** ("Method not resolved"), not a runtime fallback. The ProGuard shrink pass (`:switch:shrink`,
library = the Clearwing runtime) reports unresolved references of reachable code; keep this table in
sync with what it prints.

| Missing / limited | Used by | Plan |
|---|---|---|
| `java.nio.file.Files`, `Paths`, concrete `Path` (interface only), `FileSystems.getDefault()` = null | engine (`Files.*` ×59, `Paths.get` ×10, `Path.resolve` ×59), `kotlin.io.path` | `jdk-extras` implementation over `java.io.File` |
| `RandomAccessFile` (constructor throws `UnsupportedOperationException`) | `VanillaDatafile` reading `ftl.dat` | `jdk-extras` native implementation (`fopen/fseeko/fread`) |
| `java.util.stream.*` (absent) | 12 engine sites, `Files.walk/list` | minimal eager `Stream` + `Collectors.toList/joining` |
| `String.isBlank/strip/repeat/lines/chars` | 5 engine files | patch engine call sites |
| `java.util.Formatter`: only `%s %d %x %X %f` (+ flags/width/precision, `%n$`), no `%n %c %b %e %g` | `%n` ×3 in `MainGame`/`InGameState` | patch call sites |
| `javax.xml.*`, `org.xml.sax.*`, `org.w3c.dom.*` (absent) | JDOM2 `SAXBuilder` (17 sites via `SafeXML`), `XMLOutputter` | kXML2 + xmlpull + public-domain SAX interfaces + bridge; `javax.xml.XMLConstants` stub |
| `java.lang.reflect.Parameter` | `devutil` console (3 files) | disable reflective registration on Switch |
| `MessageDigest`: MD5 only | engine MD5 ×1 | OK |
| `java.util.regex` backed by RegExodus (not fully conformant) | 48 patterns | test in the transpiled desktop build |
| `System.getProperty` → null except `os.name`/`line.separator`; `getenv` empty; `ProcessBuilder` non-functional | `FTLFinder`, `MainGame.findFtlDat` | acceptable (optional paths) |
| `Runtime.addShutdownHook` no-op | Slipstream `DelayedDeleteHook` | acceptable |
| `java.time.Duration`, `java.util.stream.*` referenced by runtime classes themselves ("Failed to find owner" warnings) | — | warnings only |

## Observed transpiler behaviour

- Without the ProGuard pass, the Phase 1 hello transpile failed with
  `Method not resolved: java/io/OutputStreamWriter.<init>(OutputStream, Charset)` inside unused
  `kotlin.io.FilesKt__FileReadWriteKt.writer` / `ByteStreamsKt.writer`, although `javap` shows that
  constructor in the runtime's `OutputStreamWriter`. The launcher now calls that constructor directly
  as a canary; see git history for the outcome.
- Clearwing transpiles the whole runtime it ships (≈700 translation units, regexodus included) even
  when little of it is reachable; a full rebuild takes a few minutes, incremental rebuilds are quick.
- `useValueChecks` / `useLineNumbers` are emitted as `#define X true|false` but tested with `#ifdef`
  in `Clearwing.h`, so they are effectively always on in v3.1.3.
- Config keys actually parsed by `TranspilerConfig`: `mainClass`, `nonOptimized` (`reflective` is a
  legacy alias), `sourceIgnores`, `jniClasses`, `intrinsics`, `useLineNumbers`, `useValueChecks`,
  `platformOverride`, `generateProjectFiles`. `useLeakCheck`, `weakFields`, `useStackCookies`,
  `useStackTraces` are ignored.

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

## ProGuard lint results (2026-10-20, engine fully kept) and what was done

| Unresolved reference | Referenced by | Resolution |
|---|---|---|
| `java.lang.reflect.Parameter`, `Method.getParameters()` | `devutil` console (11 classes) | jdk-extras `Parameter` + `Method` override (`getParameters()` with synthetic names, no annotations); registration made fault-tolerant |
| `java.lang.invoke.{LambdaMetafactory,MethodHandle,MethodType,MethodHandles}` | Java lambdas in `InGameState`, `MainGame` | `-dontwarn java.lang.invoke.**`: the transpiler implements these bootstraps |
| `java.util.Base64` (+Encoder/Decoder) | `VanillaSaveFormat`, `ShipGenerator`, `DebugCommands` | jdk-extras `Base64` (RFC 4648 basic) |
| `java.text.BreakIterator` | Slipstream `ModUtilities` | jdk-extras simple `BreakIterator` (whitespace boundaries) |
| `java.util.logging.Logger` | `SlipstreamPatcher` | jdk-extras `Logger` + `Level` (standard streams) |
| `java.io.FilterWriter` (+ field `out`) | Slipstream `EOLWriter` | jdk-extras `FilterWriter` |
| `java.nio.file.InvalidPathException`, `java.nio.charset.CharacterCodingException` | `MainGame`, `ModUtilities` | jdk-extras |
| `Collection/List/ArrayList/HashSet.removeIf` | 6 engine classes | default method in the jdk-extras `Collection` override |
| `RandomAccessFile.readUnsignedShort` | `VanillaDatafile` | jdk-extras `RandomAccessFile` |
| `String.isBlank/strip` | `InGameState`, `MainGame` | call sites patched |
| `ZipFile.stream()`, `ZipEntry.getLastModifiedTime()` | `SlipstreamZipMod` | call sites patched |
| `GL30.glShaderSource/glGetUniformLocation/glGetAttribLocation(int, CharSequence)`, `glVertexAttribPointer(..., long)`, `glDrawElements(..., long)`, `AL.createCapabilities` → `ALCapabilities` | engine rendering / `SoundStore` | LWJGL stand-ins completed |
| `OutputStreamWriter(OutputStream, CharsetEncoder)`, `CharsetEncoder.reset()/canEncode(CharSequence)`, `StringBuffer.substring` | Slipstream `ModUtilities` (mod validation / text encoding helpers) | Slipstream is no longer force-kept: only what the engine reaches survives shrinking; re-check the lint if these reappear |

## Observed transpiler behaviour

- The bytecode visitor is ASM7: JVM 17 class files with `PermittedSubclasses` (Kotlin `sealed` on
  `jvmTarget 17`) abort with "PermittedSubclasses requires ASM9". Kotlin in `engine` and `switch`
  therefore targets JVM 11 (Java stays on 17: pattern-matching `instanceof` needs `-source 16+`).

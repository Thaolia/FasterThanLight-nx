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
| `ZipFile` (zziplib) streams have only `read()`: one native call and one `zzip_file_read` per byte (a syscall per byte for a stored entry); `getEntry` scans every entry | `SlipstreamZipMod` (`.ftl` mods are zips) | `jdk-extras` `ZipFile` on zziplib with block reads and a name map; it cost most of the 7 s hangar / START frames with large mods on the Switch (2026-10-22) |
| `java.util.stream.*` (absent) | 12 engine sites, `Files.walk/list` | minimal eager `Stream` + `Collectors.toList/joining` |
| `String.isBlank/strip/repeat/lines/chars` | 5 engine files | patch engine call sites |
| `java.util.Formatter`: only `%s %d %x %X %f` (+ flags/width/precision, `%n$`), no `%n %c %b %e %g` | `%n` ×3 in `MainGame`/`InGameState` | patch call sites |
| `javax.xml.*`, `org.xml.sax.*`, `org.w3c.dom.*` (absent) | JDOM2 `SAXBuilder` (17 sites via `SafeXML`), `XMLOutputter` | kXML2 + xmlpull + public-domain SAX interfaces + bridge; `javax.xml.XMLConstants` stub |
| `java.lang.reflect.Parameter` | `devutil` console (3 files) | disable reflective registration on Switch |
| `MessageDigest`: MD5 only | engine MD5 ×1 | OK |
| `java.util.regex` backed by RegExodus (not fully conformant) | 48 patterns | test in the transpiled desktop build |
| `System.getProperty` → null except `os.name`/`line.separator`; `getenv` empty; `ProcessBuilder` non-functional | `FTLFinder`, `MainGame.findFtlDat` | acceptable (optional paths) |
| `Runtime.addShutdownHook` no-op | Slipstream `DelayedDeleteHook` | acceptable |
| `Enum.getDeclaringClass()` returns null (stub) → `EnumMap(Map)` copy constructor derives a null key type and NPEs in `getKeyUniverse` | `LivingCrew.skills = EnumMap(Skill.entries.associateWith { 0f })`, i.e. crew generation on START in the hangar | jdk-extras overrides `java.lang.Enum` (same fields, working `getDeclaringClass()` via the superclass check for constant-specific bodies) |
| Runtime-visible annotations: instances are objects of the annotation interface class itself, and `registerClass` builds the interface-dispatch cache for every interface *except the class itself*, so calling an annotation's own members (`cmd.name`) ends in `resolveInterfaceMethod` → `NoSuchMethodError` | `ConsoleCommandProvider` (debug console registration) | `patchClearwingRuntime` (switch/build.gradle.kts) drops the `cls != clazz` exclusion in `Clearwing.cpp`; jdk-extras `Method.getAnnotation` also compares `annotation.getClass()` with the requested type |
| `Path` default methods (`resolveSibling(String)`, `startsWith/endsWith(String)`, `resolve(String)`) go through `getFileSystem().getPath()`, and there is no default `FileSystem` | `MainGame.writeRunSave` (`resolveSibling("run-save-temp.xml")`) → every run save and `continue.sav` write failed (caught, logged) | jdk-extras `Path` defaults build the other path with `Paths.get` |
| `java.io.File.renameTo` always returns `false` (stub) | every "write temp file, then move" save path (profile, run save, `continue.sav`, imported saves) | jdk-extras `Files.move` calls `rename(2)` through an inline native first and only then falls back to copy + delete |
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

## kXML2 SAX bridge (`com.pocketwormhole.nx.xml.KXmlSaxReader`)

- SAX parsers report **no character data outside the root element**; kXML2's `nextToken()` does
  report that whitespace (as `IGNORABLE_WHITESPACE` at depth 0). JDOM's `SAXHandler` buffers every
  `characters()` call and flushes it into the *current element* on the next event, so forwarding
  that whitespace made every vanilla file (comment on line 2, before `<FTL>`) fail with
  "Ill-formed XML document (multiple root elements detected)". The bridge drops depth-0
  whitespace and reports any other depth-0 text as a parse error.
- An empty document (no root element) is a parse error too ("Premature end of file"), as with
  JAXP: `SaveProfile.load` catches `JDOMException` and starts a fresh profile, whereas a root-less
  `Document` only fails later with `IllegalStateException: Root element not set`.
- A second root element must surface as a `JDOMParseException` (not a plain `JDOMException`):
  `VanillaFileSource.openXML` and Slipstream rely on it to decide between the strict and the
  sloppy parser. The bridge wraps JDOM's structural `SAXException`s into `SAXParseException`.
- Verified on the JVM by `tests/engine/kotlin/xyz/znix/xftl/KXmlBridgeTest.kt`: the five main
  vanilla data files serialize identically through JAXP and through the bridge.

- RegExodus (the runtime's `java.util.regex`) rejects Java's POSIX classes such as `\\p{Digit}`
  (`PatternSyntaxException: unknown class: {Digit}`). kotlin-stdlib's `toFloatOrNull()` /
  `toDoubleOrNull()` build such a pattern (`ScreenFloatValueRegEx`) on their first call, so any
  use anywhere in the process fails at that moment; the engine uses `String.parseFloatOrNull()`
  (`Utils.kt`) instead and `RuntimeGapLintTest` fails the JVM tests if the stdlib versions come
  back. Engine regexes were audited: none use `\\p{...}`.

## Observed runtime behaviour

- `Clearwing.cpp` v3.1.3 `registerClass` skips the class itself when filling the interface
  cache; annotation instances (objects of their interface) therefore cannot dispatch their own
  members. Patched by `patchClearwingRuntime` together with the assertion below.
- `Clearwing.cpp` v3.1.3 `runGC` asserts `obj->gcMark <= GC_MARK_COLLECTED` on every unreachable
  object, which cannot hold (an unreachable object keeps its previous non-negative mark): any
  build with assertions enabled aborts on its first collection. `:switch:transpile` rewrites the
  assertion to the intended `<= GC_MARK_END` (`patchClearwingRuntime` in `switch/build.gradle.kts`);
  Release builds (`NDEBUG`) never execute it.
- `assertm(cond, msg)` is `assert((cond) || msg)`: the string literal is always true, so none of
  the runtime's `assertm` checks ever fire, in any build. Do not rely on them to catch frame or
  exception-stack misuse; the only live assertions are the plain `assert` ones.
- `createStringLiteral` interns literals in a `std::map` behind a mutex and a `tryFinally`
  (setjmp) on every call, and generated code calls it on every evaluation of a literal, Kotlin's
  `checkNotNullParameter("name")` on nearly every public method included: 8 % of the game's
  CPU in the desktop profile. The runtime patch adds a lock-free `thread_local` cache keyed by
  the literal's address in front of the pool (literals are eternal, so cached pointers are safe).
- `pushStackFrame` / `popStackFrame` only `assertm` that a frame's `exceptionFrameDepth` is 0; a
  stale exception frame therefore survives into the next method that reuses the same
  `ctx->frames[]` slot, with a `jmp_buf` pointing into a dead C++ frame. `:switch:transpile` makes
  both reset the depth (`patchClearwingRuntime`, `Clearwing.h`). Found through a nondeterministic
  SIGSEGV in `clearCurrentException(frame=<garbage>)` reached from `IntRange.random`'s landing
  pad during a run save (see the transpiler note below).
- GC statistics are exported by the same patch (`wormholeGcCount/Nanos/MaxNanos/Allocations`,
  `wormholeObjectCount()`) for the `perf:` log line; the runtime's own GC prints are `#if false`
  and `adjustHeapUsage` has no caller, so direct `ByteBuffer` memory is not in `heapUsage`.
- The GC only marks: freeing is done by a **collection thread** (`collectionThreadFunc`) that
  takes the whole `collectedObjects` batch, runs finalizers, then for *each* object locks
  `objectsLock`, erases it from the object set, unlocks, and deletes it, reaching a safepoint only
  after the batch. `gcAlloc` takes the same lock on every allocation. On the Switch the lock
  ping-pong between the two threads made the game thread crawl at 1.2 s per frame for about a
  minute after each collection (the `perf:` line showed heap and object counts falling with
  `gc 0 runs`), and a collection requested meanwhile had to wait for the whole batch. Erasing in
  chunks under one lock made the object count drop at once, but the heap still fell at ~7 MB per
  5 s with frames of about a second for 90 s, and pinning the thread to core 2 changed nothing:
  during the drain *everything* on the game thread was 20 to 40 times slower, including the
  time inside `glBufferData`/`glDraw*` (400 ms instead of 10 ms per frame for the same calls).
  The shared resource is newlib's single malloc lock: a million `free`s on one thread against
  the allocations of the game and of the GL driver on the other, each contended handoff a
  cross-core scheduler round trip (~100 µs). The patch therefore leaves finalization on the
  collection thread, which only appends the batch to `wormholePendingFree`, and the game thread
  erases and deletes pending objects itself for ~3 ms per frame (`wormholeSweepPending`, called
  from `SwitchNative.update()`): no thread ever frees while another allocates. Objects awaiting
  the sweep keep their `FINALIZED` mark inside the object set, so the GC's stack scan is patched
  to ignore marks below `GC_MARK_START` (a stale stack slot must not resurrect them) and the
  sweep already skips them; a collection may run between slices. `GC_HEAP_THRESHOLD` was raised
  to 768 MiB because the heap now stays above the live size until the pending list drains. The
  collection thread also no longer takes `objectsLock` every millisecond to poll for a batch:
  `runGC` raises `wormholeCollectedReady` instead.

## Ryujinx (1.1.1375) and GCC 16's unwinder

- The first C++ exception unwound in the guest (the Clearwing runtime catches `std::out_of_range`
  on class lookups, openal-soft throws internally) made Ryujinx abort with
  `NotImplementedException: Unknown MRS 0xD53B2521`, then `Unknown MRS 0xD53BD0AE`: libgcc's
  unwinder reads `gcspr_el0` and runs `gcspopm` (FEAT_GCS) behind a `chkfeat x16` guard, and
  `__arm_za_disable` reads/writes `tpidr2_el0` and runs `smstop` (SME) behind the
  `__aarch64_have_sme` flag; ARMeilleure translates whole functions before running them. None of
  it executes on a Switch (ARMv8.0). `switch/tools/patch_ryujinx_mrs.py` rewrites those six
  encodings to the "feature absent" equivalents (`mov xN, #0` / `nop`) in the ELF (CMake
  post-build step, before `elf2nro`). The guest reached EGL + GL 4.3 (Mesa 20.1) before the
  aborts, so the rest of the boot is exercised by the next Ryujinx run.
- Ryujinx was discontinued in October 2024; the Ryubing fork is the maintained line if a newer
  emulator becomes necessary.

## Observed transpiler behaviour

- **`try { } catch (X) { } finally { }` on one try block is broken in v3.1.3**: the exception frames
  are pushed in exception-table order (catch first, then the `any`/finally entry), and a throw
  unwinds to the most recently pushed frame, so the finally handler runs first, pops both frames
  and rethrows; the `catch` never executes and the exception escapes the method. Kotlin's
  `use {}` behaves acceptably (its catch only records the exception), but any engine `catch` that
  shares its try with a `finally` is dead on the Switch. Platform code avoids the pattern; engine
  sites are listed in `docs/PORTING_NOTES.md` as they are found.

- **A `return` inside a `try` can leave the exception frame pushed.** Of the 397 generated methods
  with try blocks, exactly one does it: kotlin-stdlib's `IntRange.random(Random)` (`try { return
  random.nextInt(this) } catch (e: IllegalArgumentException) { throw NoSuchElementException }`),
  called from 18 engine classes (`RandomWithChance`, `Ship`, `ShipGenerator`, `Event`, `GameMap`,
  `LootPool`...). The generated `return temp0` runs `popStackFrame` without `popExceptionFrame`.
  With the runtime patch above the leak is contained to the method itself; a `break`/`continue`
  variant inside a live method would still land later exceptions in a finished handler (none
  found by the scan in `docs/TESTPLAN.md`). Re-run that scan after any Clearwing upgrade.

- `useValueChecks` / `useLineNumbers` in `switch.json` have no effect: `Config.h` turns them into
  `#define USE_VALUE_CHECKS true|false`, but `Clearwing.h` tests the macros with `#ifdef`, so
  `NULL_CHECK`, `CHECK_CAST`, `ARRAY_ACCESS` bounds checks and the per-statement
  `frameRef->lineNumber` store are always compiled in. `:switch:transpile` rewrites those
  `#ifdef`s to `#if`, and the CMake option `WORMHOLE_RUNTIME_CHECKS=OFF`
  (`-Pwormhole.runtimeChecks=false`) defines both as 0. Without the checks a Java null
  dereference, bad cast or out-of-bounds index is undefined behaviour (a crash on the Switch,
  no exception, no stack trace) instead of an exception the game loop could survive; the engine
  catches none of those exceptions on purpose, so the only behavioural difference is in bugs.
  Measured on the desktop Release build and on the Switch (2026-10-21, `docs/TESTPLAN.md`): no
  gain outside run to run noise on either, binary 7 % smaller. The default stays ON.

- The bytecode visitor is ASM7: JVM 17 class files with `PermittedSubclasses` (Kotlin `sealed` on
  `jvmTarget 17`) abort with "PermittedSubclasses requires ASM9". Kotlin in `engine` and `switch`
  therefore targets JVM 11 (Java stays on 17: pattern-matching `instanceof` needs `-source 16+`).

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

## Engine source patches for the Clearwing runtime (Phase 3)

| File | Change | Why |
|---|---|---|
| `xyz/znix/xftl/game/InGameState.java` | `cloneMessage.isBlank()` → `trim().isEmpty()` | `String.isBlank` (Java 11) absent |
| `xyz/znix/xftl/game/MainGame.java` | `.strip()` → `.trim()` when reading `ftl-path.txt` | `String.strip` (Java 11) absent |
| `xyz/znix/xftl/modding/SlipstreamPatcher.kt` (`SlipstreamZipMod`, `PatchedXMLCache`) | `zip.stream()` → `Collections.list(zip.entries()).stream()`; `entry.lastModifiedTime.toMillis()` → `entry.time` | the runtime's `ZipFile`/`ZipEntry` have no `stream()` / `FileTime` |
| `xyz/znix/xftl/devutil/ConsoleCommand.kt` | each console command registration wrapped in try/catch (warning + skip) | parameter annotations are not retained by the Clearwing runtime, so commands relying on `@ParType` cannot be described; they must not abort startup |
| `org.lwjgl.openal.AL.createCapabilities` (Android shim too) | returns an `ALCapabilities` like LWJGL | engine compiled against the LWJGL API |
| `org.lwjgl.openal.AL10.alSourceUnqueueBuffers` (Android shim) | returns void, raises `AL_INVALID_VALUE` | same |
| `xyz/znix/xftl/crew/AbstractCrew.kt`, `xyz/znix/xftl/Utils.kt` | `attackTimer` parsed with a new `String.parseFloatOrNull()` (try `toFloat()`) instead of kotlin-stdlib's `toFloatOrNull()` | the stdlib version compiles a `\\p{Digit}` regex on first use, which RegExodus rejects: loading a save with a crew member mid-attack threw `PatternSyntaxException` and CONTINUE silently stayed on the menu (first seen on the Switch, 2026-10-21). `RuntimeGapLintTest` keeps the pattern out |
| `xyz/znix/xftl/game/MainGame.java` `saveProfile()` | the temp file's `BufferedWriter` is closed before `Files.move` (the run save already did it that way) | upstream renamed the temp file while the writer still held the whole XML in its buffer, relying on POSIX rename-of-an-open-file semantics; with a copy-based move (the Clearwing runtime's `File.renameTo` is a stub) or a filesystem that refuses to rename open files, the profile came out empty and the next launch died on "Root element not set" |

## Engine changes for the Switch platform layer (Phase 4)

| File | Change | Why |
|---|---|---|
| `xyz/znix/xftl/rendering/Cursor.kt` (the Android stub, not upstream's GLFW cursor) | keeps its `ResourceContext` and `Datafile`, exposes `image` / `overlayImage` loaded on first use into that context | the Switch draws a software cursor for the controller from FTL's own cursor PNGs; the Android app is unaffected |
| `xyz/znix/xftl/game/InGameState.java` | the cursor cache moves from `InGameState.getCursor(path)` to `GameContent.getCursor(path)` (the old method delegates) | `SwitchGameContainer` needs FTL's plain pointer for states that return no cursor (main menu) and only has the `GameContent` |
| `org/newdawn/slick/opengl/PreparedImageData.java` (new), `xyz/znix/xftl/rendering/TextureLoader.kt` | marker interface; `loadTexture` skips the premultiply and padding-replication passes when the image data implements it | the Switch's stb_image provider (`NativePngImageData`) does both passes natively while writing the pixels; the Java passes cost seconds per screen in transpiled code. Other providers (Android, PNGImageData) are unaffected |
| `xyz/znix/xftl/rendering/BulkRenderer.kt` | `putFloats(FloatArray, count)` with an optional static `floatWriter` (`FloatWriter` interface); `updateTransformMatrix` rebuilds its matrix only when the screen size changes | the Switch installs a native memcpy writer: each transpiled `ByteBuffer.putFloat` is a call chain, and the per-flush matrix refill was nine of them per draw. Default path unchanged (loop of `putFloat`) |
| `xyz/znix/xftl/rendering/BulkImageRenderer.kt` | `pushImage` transforms the four corners once and writes the six vertices (48 floats) through `putFloats` instead of six `pushVert` calls | same arithmetic and vertex order, 48 buffer calls become one; `pushVert` stays for other callers |
| `xyz/znix/xftl/rendering/Graphics.kt`, `BulkImageRenderer.kt`, `SILFontLoader.kt`, `Utils.kt` (`drawStenciled`) | image draws are batched per (texture, filtering) and flushed by `Graphics.flushImages()` before any colour draw, `clear`, stencil state change, text flush, or at the end of the frame (`SwitchGameContainer`); pushed UVs are absolute texture pixels and `BulkImageRenderer.flush(texture)` uses a scale-only UV matrix, so sub-images of one texture share a draw | every image was its own draw call (~500 per frame, ~20 µs each in the Switch's driver plus the flush path in transpiled code); draw order is preserved by flushing at every state change, verified pixel for pixel on the desktop replays |
| `org/newdawn/slick/opengl/AtlasableImageData.java` (new), `xyz/znix/xftl/rendering/TextureAtlas.kt` (new), `TextureLoader.kt`, `Image.kt`, `crew/AbstractCrew.kt`, `crew/LivingCrew.kt` | `loadImage(context, stream, path)` packs image data that reports `isAtlasable()` into shared 2048 px `TextureAtlas` textures (one `TextureAtlasSet` per `ResourceContext`, freed with it; shelf packing; `glTexSubImage2D` of the decoder's `(w+2)x(h+2)` buffer with a one-pixel replicated-edge gutter); `Image` gains `sheetX/sheetY` (position within the loaded image, carried through `getSubImage`) and the two crew sites that read a frame out of another sheet use them instead of `textureOffsetX/Y` | with one texture per PNG the draw batching merged little (~500 draws per flight frame on the Switch); atlases let UI and ship sprites share textures so consecutive draws merge. `textureOffsetX/Y` are atlas coordinates now, so cross-sheet lookups (crew background and colour layers) need the sheet-relative position. The gutter reproduces the clamp / edge-replication sampling of a standalone texture, checked pixel for pixel on the replays. Only `AtlasableImageData` providers (the Switch's stb_image decoder) take this path; `ShelfPackerTest` covers the packer |
| `xyz/znix/xftl/rendering/Graphics.kt`, `QuadVertexSink.kt` (new), `BulkRenderer.kt`, `BulkColourRenderer.kt`, `Texture.kt`, `TextureAtlas.kt`, `TextureLoader.kt`, `SILFontLoader.kt`, `WindowRenderer.kt`, `weapons/BeamBlueprint.kt` | colour fills (`fillRect`, hence `drawRect` and axis-aligned `drawLine`) and `drawCustomQuads` ride the image batch as quads of an opaque white texel every atlas reserves (`Texture.solidU/V`, `TextureAtlas.solidTexture` as the fallback when the batch's texture has none; `drawCustomQuads` takes a `QuadVertexSink`, which `BulkColourRenderer` implements, and `Graphics.SolidQuadSink` turns its four vertices into two triangles); text (`SILFontLoader`) and window tiles (`WindowRenderer`) push into `Graphics.imageBatch(image)` with texture-pixel UVs instead of their own renderers, and the Latin glyph sheets (`MonochromeImage`, now `AtlasableImageData`) go into the atlases via `TextureLoader.loadImage(context, imageData)`; `drawBatched` only flushes the images when a colour renderer has vertices (`BulkRenderer.hasPending`); ovals, arcs and diagonal lines keep the colour renderers and flush the batch first, as does the fill path when no atlas exists yet | after the atlas the in-flight frame still cost ~445 draws: every fill and every string was its own draw call and broke the image batch. The image shader with a white opaque texel gives exactly the filter colour (`texColour / a * filter` with `a = 1`), so fills render as before; `drawStringPaired` pushes all background glyphs then all foreground ones, the order its two flushes had; hangar frame pixel identical on the desktop replay |
| `xyz/znix/xftl/sys/LoadStats.kt` (new), `Datafile.kt` (`parseXML`), `rendering/TextureLoader.kt` (`loadImage(context, stream, path)`), `game/SoundManager.kt` (`switchMusicInternal`), `sys/OpenALStreamPlayer.java` (`play`) | per-frame counters of images decoded + uploaded, XML files parsed and music streams opened + primed, with their time; the Switch container prints them on any frame of 80 ms or more (`perf: slow frame`) and resets them each frame | the Switch log showed 225 to 770 ms frames at beacon jumps and events with only the SD byte counts to go on; the line says whether a hitch was images, XML, the first music buffers (`startPlayback` decodes three 80 KB sections of Vorbis on the game thread) or none of them (a collection) |
| `xyz/znix/xftl/sys/PlatformSpecific.kt` (`showLoading`), `game/MainGame.java` (`switchToShipSelect`, `startNewGame`, `loadSavedGame`, `continueVanillaSave`), `game/InGameState.java` (the beacon change at the end of the jump-out animation) | `PlatformSpecific.showLoading()`, a no-op by default, is called right before each long synchronous load; the Switch container draws the current screen again with a "LOADING..." label and presents it | the Switch has no loading thread: the hangar takes ~3 s to load, a run ~2 s, a beacon jump 0.4 to 1.9 s, and the player only saw the frame freeze |
| `xyz/znix/xftl/Datafile.kt` (`loadWithMods`, `parseXML`) | the mod order file, each mod loaded and each patched XML cached are reported through `Log.info` instead of `println` | on the Switch stdout only reaches nxlink; `log.txt` must say whether `order.txt` was read and which mods applied |
| `xyz/znix/xftl/sys/FTLFinder.kt` (`findSteam`) | returns no candidates when `user.home` is unset instead of dereferencing the null | `System.getProperty("user.home")` is null on the Clearwing runtime, so a Switch without `ftl.dat` crashed on the way to the "ftl.dat not found" screen instead of showing it (found by a desktop replay in a bare directory) |
| `xyz/znix/xftl/sys/PlatformSpecific.kt` (`loadingTick`), `Datafile.kt` (`read`, `parseXML`) | every file read or XML parse calls `PlatformSpecific.loadingTick()`, a no-op by default | the Switch must keep answering its applet loop during a load: with two big mods the hangar and run start took 7 to 8 s without a single `appletMainLoop()`, and the console then disconnected the attached Joy-Cons |
| `xyz/znix/xftl/sys/LoadStats.kt` (`phase`, `PHASE_*`), `PlatformSpecific.kt` (`loadPhase`), `rendering/TextureLoader.kt`, `Datafile.kt`, `game/SoundManager.kt`, `sys/OpenALStreamPlayer.java` | each load step reports what it is doing (image decode, image upload, XML parse, music start, none) through `PlatformSpecific.loadPhase`, a no-op by default | the Switch's controller diagnostics record the step during which the console disconnected the attached Joy-Cons |
| `xyz/znix/xftl/sys/OpenALStreamPlayer.java` | a player built on source `-1` (no OpenAL device) is `silent`: it keeps the track bookkeeping and skips every AL call instead of throwing | upstream died at start-up whenever `alcOpenDevice` failed; the Switch should start without audio, and the desktop replays no longer fail when WSLg's PulseAudio is briefly away |
| `xyz/znix/xftl/rendering/Texture.kt` | `bind` records `currentFiltering` | upstream compared against it but never set it, so both `glTexParameteri` calls ran on every bind (two driver calls per image drawn) |
| `xyz/znix/xftl/rendering/BulkRenderer.kt`, `BulkImageRenderer.kt`, `BulkColourRenderer.kt` | vertex attribute pointers are recorded in the VAO once at construction (VBO bound then) instead of on every flush; the pixel-to-NDC uniform is uploaded only when the screen size changes, tracked per shader programme (`ScreenTransform` in each companion, reset when the programme is recreated); the image renderer streams its vertices into a ring inside its VBO (`streamVertexData`: `glBufferSubData` at a moving offset, `glBufferData(size, NULL)` only when it wraps, drawn with `glDrawArrays(first = offset / stride)`); the UV matrix is built in a `float[9]` and written with `writeFloats` | ~13 GL calls and nine buffer puts per image drawn on the Switch, where every call is a transpiled native shim plus mesa validation; the colour renderer keeps `glBufferData` per flush because its quad path draws with element indices (no base vertex on GLES 3.0) |

## Known Clearwing v3.1.3 hazard: `catch` + `finally` on one try (see docs/RUNTIME_GAPS.md)

Engine sites where a `catch` shares its try with a `finally` (the catch is dead on the Switch):

| Site | Impact |
|---|---|
| `com/jcraft/jorbis/VorbisFile.java` `VorbisFile(String)` | unused constructor (the engine streams from memory) |
| `net/vhati/modmanager/core/ModUtilities.validateModFile` | mod validation report, not used by the game |
| `net/vhati/modmanager/xml/JDOMModMetadataReader` | a broken mod `metadata.xml` would propagate its exception instead of being recorded; revisit when mods are tested |


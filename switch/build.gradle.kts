import java.time.LocalDateTime
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    kotlin("jvm")
    java
}

// Homebrew metadata (NACP). appName names the transpiled C++ project and its binaries (codename);
// nroName is the file players get, appTitle what the Homebrew Menu shows.
val appName = "WormholeNX"
val appTitle = "FasterThanLight NX"
val nroName = "FasterThanLight-nx"
val appAuthor = "Pocket Wormhole contributors"
// -Pwormhole.version overrides it: CI passes the release tag (v1.0 / nx-v1.0 -> 1.0).
version = providers.gradleProperty("wormhole.version").getOrElse("1.0")

// Everything generated lives under wormhole.buildRoot (see gradle.properties): the Gradle build
// directory, the transpiled C++ project and its CMake build trees.
val buildRoot: String = providers.gradleProperty("wormhole.buildRoot")
    .orElse(System.getProperty("user.home") + "/build/FTL_switch").get()
layout.buildDirectory.set(file("$buildRoot/gradle/switch"))
val distDir = file("$buildRoot/gradle/switch/dist")
val cppDir = file("$buildRoot/$appName")
val devkitPro: String = System.getenv("DEVKITPRO") ?: "/opt/devkitpro"

// Clearwing VM: Java bytecode -> C++ transpiler (fat jar, bundles its own java.* runtime).
val transpiler: Configuration by configurations.creating { isTransitive = false }
// ProGuard (shrink only) trims unreachable methods before the transpile; see proguard.pro.
val proguard: Configuration by configurations.creating
// The Clearwing java.* runtime, extracted by :jdk-extras from the transpiler fat jar.
val clearwingRuntime: Configuration by configurations.creating

dependencies {
    transpiler("com.thelogicmaster.clearwing-vm:transpiler:v3.1.3")
    proguard("com.guardsquare:proguard-base:7.7.0")
    clearwingRuntime(project(mapOf("path" to ":jdk-extras", "configuration" to "clearwingRuntime")))
    implementation(kotlin("stdlib"))
    implementation(project(":engine"))
    // Runtime additions (kXML2 SAX bridge for XmlParsers) are compile-time only here: they reach
    // the Switch through the transpiler input, not the JVM runtime classpath.
    compileOnly(project(":jdk-extras"))
    // Pure-Java XML pull parser used behind JDOM2 on the Switch (no JAXP in the Clearwing runtime);
    // the kxml2 jar bundles the org.xmlpull.v1 interfaces.
    implementation("net.sf.kxml:kxml2:2.3.0")
    // JVM tests of the platform layer's pure-Kotlin parts (controls.ini parser).
    testImplementation("junit:junit:4.13.2")
}

sourceSets {
    test {
        kotlin.srcDir("../tests/switch/kotlin")
    }
}

java {
    // Java sources use Java 16+ syntax (pattern-matching instanceof); their class files carry no
    // attribute the transpiler's ASM7 visitor rejects.
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        // JVM 11 class files for Kotlin: on JVM 17 sealed classes get a PermittedSubclasses
        // attribute, which the Clearwing transpiler's ASM7 visitor rejects.
        jvmTarget.set(JvmTarget.JVM_11)
        // Keep invokedynamic out of the bytecode where Kotlin offers a class-based alternative:
        // Clearwing only supports LambdaMetafactory and StringConcatFactory bootstraps.
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-XDstringConcat=inline")
}

fun Project.bash(dir: File, script: String, env: Map<String, String> = emptyMap()) {
    exec {
        workingDir = dir
        environment(env)
        commandLine("bash", "-c", script)
    }
}

fun jdkExtrasJar(): File = project(":jdk-extras").tasks.named<Jar>("jar").get().archiveFile.get().asFile

val shrunkJar = layout.buildDirectory.file("shrunk.jar")
val shrink by tasks.registering(JavaExec::class) {
    group = "switch"
    description = "ProGuard shrink pass: drop unreachable classes/methods before transpiling"
    dependsOn("classes", ":jdk-extras:jar")
    // As an input, the configuration also brings in the task that extracts the runtime jar: a
    // clean build (CI) otherwise reaches ProGuard before clearwing-runtime.jar exists.
    inputs.files(clearwingRuntime)
    classpath = proguard
    mainClass.set("proguard.ProGuard")
    doFirst {
        // ProGuard's own up-to-date check would keep a jar left truncated by a failed run.
        delete(shrunkJar)
        val classDirs = sourceSets.main.get().output.classesDirs.files.filter { it.isDirectory }
        val libs = configurations.runtimeClasspath.get().files.filter { it.isFile }
        // Classes only: the engine resources travel through romfs, not through the transpiler.
        val injars = (classDirs + libs).joinToString(File.pathSeparator) { it.absolutePath + "(**.class)" }
        // jdk-extras goes first so its overrides shadow the bundled runtime classes; it is a library
        // here (never shrunk) and is handed to the transpiler as a second --input below.
        val libraryjars = listOf(jdkExtrasJar(), clearwingRuntime.singleFile).joinToString(File.pathSeparator) { it.absolutePath }
        args(
            "@" + file("proguard.pro").absolutePath,
            "-forceprocessing",
            "-injars", injars,
            "-outjars", shrunkJar.get().asFile.absolutePath,
            "-libraryjars", libraryjars,
        )
    }
}

// Clearwing v3.1.3 ships one assertion that cannot hold: in runGC an unreachable object still
// carries its previous (non-negative) mark, so `gcMark <= GC_MARK_COLLECTED` fails on the first
// collection of any build with asserts enabled (CMAKE_BUILD_TYPE=Debug). Release builds define
// NDEBUG and never see it. The intended check is the mark range.
// Second patch: registerClass builds the interface-dispatch cache for every interface of a class
// except the class itself. Annotation instances are objects of their annotation interface, so
// calling the annotation's own members (`cmd.name`) went through resolveInterfaceMethod with no
// cache entry and threw NoSuchMethodError. Including the class itself is harmless for real classes.
// Third group: GC statistics (run count, time, allocations, live objects) exported as plain symbols
// that SwitchNative.cpp's periodic `perf:` log line reads; the runtime keeps no such counters and its
// own GC prints sit behind `#if false`.
// Clearwing.h: v3.1.3 generates `IntRange.random(Random)` (kotlin-stdlib) with a `return` inside
// its try block that never pops the exception frame, and the runtime's `assertm` is inert
// (`assert((cond) || msg)`), so the stale landing pad was inherited by the next method using that
// stack slot and the next IllegalArgumentException longjmp'ed into a dead frame (SIGSEGV after a
// run save / the debug console). Resetting the depth on push and pop closes that class of leak.
fun patchClearwingRuntime(srcDir: File) {
    patchFile(File(srcDir, "Clearwing.cpp"), listOf(
        // String literal pool: a lock-free per-thread cache in front of the mutex + tryFinally (setjmp)
        // lookup. Generated code evaluates createStringLiteral on every use of a literal, Kotlin's
        // parameter null checks included, and the pool lookup was 8 % of the game's CPU time.
        "#include \"Clearwing.h\"\n\n#include \"java/lang/String.h\"\n" to
            "#include \"Clearwing.h\"\n\n#include <unordered_map>\n#include \"java/lang/String.h\"\n",
        "jstring createStringLiteral(jcontext ctx, StringLiteral literal) {\n" +
        "    static std::map<const char *, jstring> pool;\n" +
        "    static std::mutex lock;\n" +
        "    jstring value{};\n" to
            "jstring createStringLiteral(jcontext ctx, StringLiteral literal) {\n" +
            "    static std::map<const char *, jstring> pool;\n" +
            "    static std::mutex lock;\n" +
            "    // Wormhole NX: literals are eternal, so a per-thread cache keyed by the literal's address needs no lock.\n" +
            "    thread_local std::unordered_map<const char *, jstring> cache;\n" +
            "    if (auto cached = cache.find(literal.string); cached != cache.end())\n" +
            "        return cached->second;\n" +
            "    jstring value{};\n",
        "        pool[literal.string] = value;\n    });\n    return value;\n}" to
            "        pool[literal.string] = value;\n    });\n    cache[literal.string] = value;\n    return value;\n}",
        "assert(obj->vtable > 10 && obj->gcMark <= GC_MARK_COLLECTED);" to
            "assert(obj->vtable > 10 && obj->gcMark <= GC_MARK_END);",
        "if (cls != clazz && cls->access & 0x0200) { // ACC_INTERFACE" to
            "if (cls->access & 0x0200) { // ACC_INTERFACE (Wormhole NX: the class itself too, for annotation instances)",
        "void runGC(jcontext ctx) {" to
            "std::atomic<int64_t> wormholeGcCount{0}, wormholeGcNanos{0}, wormholeGcMaxNanos{0}, wormholeGcAllocations{0}; // Wormhole NX perf stats\n" +
            "extern \"C\" int64_t wormholeObjectCount() { return objects ? (int64_t) objects->size() : 0; }\n" +
            "void runGC(jcontext ctx) {",
        "    allocationsSinceCollection = 0;\n\n    objectsLock.unlock();" to
            "    wormholeGcAllocations += allocationsSinceCollection;\n    allocationsSinceCollection = 0;\n\n    objectsLock.unlock();",
        "    lastCollectionHeapUsage = heapUsage;\n\n    running = false;" to
            "    lastCollectionHeapUsage = heapUsage;\n\n" +
            "    {\n" +
            "        int64_t gcNanos = std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::system_clock::now() - blockTime).count();\n" +
            "        wormholeGcNanos += gcNanos;\n" +
            "        if (gcNanos > wormholeGcMaxNanos) wormholeGcMaxNanos = gcNanos;\n" +
            "        wormholeGcCount++;\n" +
            "        wormholeCollectedReady = true;\n" +
            "    }\n" +
            "    running = false;",
        "        while (true) { // Todo\n" +
        "            objectsLock.lock();\n" +
        "            if (!collectedObjects.empty()) {\n" +
        "                collected = collectedObjects;\n" +
        "                collectedObjects.clear();\n" +
        "                assert(collected[0]->vtable > 10);\n" +
        "            }\n" +
        "            objectsLock.unlock();\n" to
            "        while (true) { // Todo\n" +
            "            if (wormholeCollectedReady.exchange(false)) { // Wormhole NX: no lock polling against the game thread\n" +
            "            objectsLock.lock();\n" +
            "            if (!collectedObjects.empty()) {\n" +
            "                collected = collectedObjects;\n" +
            "                collectedObjects.clear();\n" +
            "                assert(collected[0]->vtable > 10);\n" +
            "            }\n" +
            "            objectsLock.unlock();\n" +
            "            }\n",
        "static void collectionThreadFunc(jcontext ctx) {\n    static std::vector<jobject> collected;\n\n    attachThread(ctx);\n" to
            "// Wormhole NX: collected objects are erased and deleted by the game thread in budgeted slices\n" +
            "// (wormholeSweepPending, called every frame by SwitchNative.cpp) instead of by this thread.\n" +
            "// Freeing a collection's million objects from another thread fought the game thread (and the GL\n" +
            "// driver) for newlib's single malloc lock on the Switch: every allocation waited for a cross-core\n" +
            "// handoff, a second per frame for a minute after each collection, whatever core this thread used.\n" +
            "static std::vector<jobject> wormholePendingFree;\n" +
            "static std::mutex wormholePendingLock;\n" +
            "static std::atomic<bool> wormholeCollectedReady{false};\n" +
            "std::atomic<int64_t> wormholeSweepEraseNanos{0}, wormholeSweepFreeNanos{0}, wormholeSweptObjects{0};\n" +
            "extern \"C\" int64_t wormholePendingCount() {\n" +
            "    std::lock_guard lock(wormholePendingLock);\n" +
            "    return (int64_t) wormholePendingFree.size();\n" +
            "}\n" +
            "/// Game thread only, outside runGC: erases and deletes pending objects for about budgetNanos.\n" +
            "extern \"C\" void wormholeSweepPending(int64_t budgetNanos) {\n" +
            "    auto start = std::chrono::steady_clock::now();\n" +
            "    jobject batch[256];\n" +
            "    while (true) {\n" +
            "        int n = 0;\n" +
            "        {\n" +
            "            std::lock_guard lock(wormholePendingLock);\n" +
            "            while (n < 256 && !wormholePendingFree.empty()) {\n" +
            "                batch[n++] = wormholePendingFree.back();\n" +
            "                wormholePendingFree.pop_back();\n" +
            "            }\n" +
            "        }\n" +
            "        if (n == 0)\n" +
            "            return;\n" +
            "        auto eraseStart = std::chrono::steady_clock::now();\n" +
            "        objectsLock.lock();\n" +
            "        for (int i = 0; i < n; i++)\n" +
            "            objects->erase(batch[i]);\n" +
            "        objectsLock.unlock();\n" +
            "        auto freeStart = std::chrono::steady_clock::now();\n" +
            "        wormholeSweepEraseNanos += std::chrono::duration_cast<std::chrono::nanoseconds>(freeStart - eraseStart).count();\n" +
            "        for (int i = 0; i < n; i++) {\n" +
            "            jobject obj = batch[i];\n" +
            "            heapUsage -= ((jclass) obj->clazz)->size + (int64_t) sizeof(ObjectMonitor);\n" +
            "            delete (ObjectMonitor *) obj->monitor;\n" +
            "            memset(obj, 0, sizeof(java_lang_Object));\n" +
            "            obj->gcMark = GC_MARK_DESTROYED;\n" +
            "            obj->clazz = 1;\n" +
            "            obj->vtable = 2;\n" +
            "            obj->monitor = 3;\n" +
            "            delete[] (char *) obj;\n" +
            "        }\n" +
            "        auto freeEnd = std::chrono::steady_clock::now();\n" +
            "        wormholeSweepFreeNanos += std::chrono::duration_cast<std::chrono::nanoseconds>(freeEnd - freeStart).count();\n" +
            "        wormholeSweptObjects += n;\n" +
            "        if (freeEnd - start > std::chrono::nanoseconds(budgetNanos))\n" +
            "            return;\n" +
            "    }\n" +
            "}\n" +
            "static void collectionThreadFunc(jcontext ctx) {\n    static std::vector<jobject> collected;\n\n    attachThread(ctx);\n",
        "                for (jobject obj : collected) {\n" +
        "                    objectsLock.lock();\n" +
        "                    objects->erase(obj);\n" +
        "                    objectsLock.unlock();\n\n" +
        "                    heapUsage -= ((jclass) obj->clazz)->size + (int64_t) sizeof(ObjectMonitor);\n\n" +
        "                    delete (ObjectMonitor *) obj->monitor;\n\n" +
        "                    memset(obj, 0, sizeof(java_lang_Object)); // Erase collected objects to make memory bugs easier to catch\n" +
        "                    obj->gcMark = GC_MARK_DESTROYED;\n" +
        "                    obj->clazz = 1;\n" +
        "                    obj->vtable = 2;\n" +
        "                    obj->monitor = 3;\n\n" +
        "                    delete[] (char *) obj;\n" +
        "                }\n\n" +
        "                collected.clear();" to
            "                // Wormhole NX: handed to the game thread, see wormholeSweepPending above.\n" +
            "                {\n" +
            "                    std::lock_guard lock(wormholePendingLock);\n" +
            "                    wormholePendingFree.insert(wormholePendingFree.end(), collected.begin(), collected.end());\n" +
            "                }\n" +
            "                collected.clear();",
        // Stale stack slots may still point at objects awaiting the sweep; they must not be marked live.
        "                const auto obj = frame.frame[j].o;\n                if (objects->contains(obj))\n" to
            "                const auto obj = frame.frame[j].o;\n                if (objects->contains(obj) && obj->gcMark >= GC_MARK_START) // Wormhole NX: not objects awaiting wormholeSweepPending\n",
    ))
    patchFile(File(srcDir, "Clearwing.cpp"), gcPhasePatches)
    patchFile(File(srcDir, "Clearwing.h"), listOf(
        // Config.h defines USE_VALUE_CHECKS / USE_LINE_NUMBERS as true or false, but the macros test
        // them with #ifdef, so the checks were always compiled in. Test the value instead so that
        // -DUSE_VALUE_CHECKS=0 -DUSE_LINE_NUMBERS=0 (CMake option WORMHOLE_RUNTIME_CHECKS) work.
        "#ifdef USE_VALUE_CHECKS" to "#if USE_VALUE_CHECKS",
        "#ifdef USE_LINE_NUMBERS" to "#if USE_LINE_NUMBERS",
        "    assertm(frameRef->exceptionFrameDepth == 0, \"Exception frame was not popped\");" to
            "    frameRef->exceptionFrameDepth = 0; // Wormhole NX: a try block that returns leaves its frame pushed (docs/RUNTIME_GAPS.md)",
        "    assertm(ctx->frames[ctx->stackDepth - 1].exceptionFrameDepth == 0, \"Exception frame was not popped\");" to
            "    ctx->frames[ctx->stackDepth - 1].exceptionFrameDepth = 0; // Wormhole NX: see pushStackFrame",
    ))
}

// GC phase for the Switch's controller diagnostics (SwitchNative.cpp): 1 while the collector waits
// for the other Java threads to reach a safepoint, 2 while it marks and sweeps, 0 otherwise; how
// long the last collection waited; and the last collection's split over runGC's own timestamps
// (wait, roots, classes, static fields, stacks, deep chains, collect), logged for long ones.
val gcPhasePatches = listOf(
    "extern \"C\" int64_t wormholeObjectCount() {" to
        "std::atomic<int> wormholeGcPhase{0}; std::atomic<int64_t> wormholeGcWaitNanos{0}; // Wormhole NX diagnostics\n" +
        "std::atomic<int64_t> wormholeGcSplitNanos[7];\n" +
        "extern \"C\" int64_t wormholeObjectCount() {",
    "    auto blockTime = std::chrono::system_clock::now();\n" to
        "    auto blockTime = std::chrono::system_clock::now();\n    wormholeGcPhase = 1; // Wormhole NX: waiting for the other threads\n",
    "    auto copyTime = std::chrono::system_clock::now();\n" to
        "    auto copyTime = std::chrono::system_clock::now();\n" +
        "    wormholeGcWaitNanos = std::chrono::duration_cast<std::chrono::nanoseconds>(copyTime - blockTime).count();\n" +
        "    wormholeGcPhase = 2; // Wormhole NX: marking and sweeping\n",
    "    running = false;\n\n    popStackFrame(ctx, nullptr);" to
        "    wormholeGcPhase = 0; // Wormhole NX\n    running = false;\n\n    popStackFrame(ctx, nullptr);",
    "    wormholeGcPhase = 0; // Wormhole NX\n" to
        "    {\n" +
        "        auto ns = [](auto a, auto b) { return (int64_t) std::chrono::duration_cast<std::chrono::nanoseconds>(b - a).count(); };\n" +
        "        wormholeGcSplitNanos[0] = ns(blockTime, copyTime);\n" +
        "        wormholeGcSplitNanos[1] = ns(copyTime, markClassesTime);\n" +
        "        wormholeGcSplitNanos[2] = ns(markClassesTime, markStaticFieldsTime);\n" +
        "        wormholeGcSplitNanos[3] = ns(markStaticFieldsTime, markStackTime);\n" +
        "        wormholeGcSplitNanos[4] = ns(markStackTime, markDeepTime);\n" +
        "        wormholeGcSplitNanos[5] = ns(markDeepTime, collectTime);\n" +
        "        wormholeGcSplitNanos[6] = ns(collectTime, std::chrono::system_clock::now());\n" +
        "    }\n" +
        "    wormholeGcPhase = 0; // Wormhole NX\n",
)

fun patchFile(file: File, patches: List<Pair<String, String>>) {
    var text = file.readText()
    for ((broken, fixed) in patches) {
        if (text.contains(fixed)) continue // already patched (a fixed text may still contain the broken one)
        check(text.contains(broken)) { "${file.name} pattern not found: $broken (runtime version changed?)" }
        text = text.replace(broken, fixed)
    }
    file.writeText(text)
}

val transpile by tasks.registering {
    group = "switch"
    description = "Transpile the JVM classes to C++ with Clearwing and sync the C++ project into $cppDir"
    dependsOn(shrink)
    doLast {
        delete(distDir)
        javaexec {
            classpath = files(transpiler.singleFile)
            mainClass.set("com.thelogicmaster.clearwing.Transpiler")
            // Later inputs win: jdk-extras overrides the runtime classes bundled in the transpiler.
            args(listOf("--input", shrunkJar.get().asFile.absolutePath, jdkExtrasJar().absolutePath) + listOf(
                "--output", distDir.absolutePath,
                "--source", file("src/main/java").absolutePath, rootProject.file("jdk-extras/src/main/java").absolutePath,
                "--config", file("switch.json").absolutePath,
            ))
        }
        patchClearwingRuntime(File(distDir, "src"))
        copy { from("src/main/cpp"); into(File(distDir, "src/native")) }
        copy { from(rootProject.file("third_party/stb")); into(File(distDir, "src/native/stb")) }
        copy { from("CMakeLists.txt", "icon.jpg"); into(distDir) }
        copy { from("tools"); into(File(distDir, "tools")) }
        copy { from("src/main/romfs"); into(File(distDir, "romfs")) }
        // Engine resources (shaders, baked data, fonts, XML) -> romfs:/resources/**
        copy { from(rootProject.file("engine/src/main/resources")); into(File(distDir, "romfs/resources")) }
        File(distDir, "romfs").mkdirs()
        // Logged at start-up (SwitchLauncher): a log.txt then says which build produced it.
        val commit = try {
            val git = ProcessBuilder("git", "describe", "--always", "--dirty").directory(rootDir)
                .redirectErrorStream(true).start()
            git.inputStream.bufferedReader().readText().trim().also { git.waitFor() }
        } catch (e: Exception) {
            "unknown"
        }
        val builtAt = LocalDateTime.now().withNano(0).toString().replace('T', ' ')
        File(distDir, "romfs/version.txt").writeText("$appTitle $version, commit $commit, built $builtAt\n")
        cppDir.mkdirs()
        // --checksum: only files whose content changed are rewritten, so CMake rebuilds incrementally.
        bash(distDir.parentFile, "rsync -crh --delete --checksum --exclude '/build-*' --exclude '/sdmc' --exclude '/*.log' '${distDir.absolutePath}/' '${cppDir.absolutePath}/'")
    }
}

// -Pwormhole.desktopBuildType=Release builds an optimised host binary in build-desktop-release (for
// timings comparable to the Release NRO); the default Debug build keeps asserts and symbols.
val desktopBuildType: String = providers.gradleProperty("wormhole.desktopBuildType").getOrElse("Debug")
val desktopBuildDir: String = if (desktopBuildType == "Debug") "build-desktop" else "build-desktop-${desktopBuildType.lowercase()}"

// ccache, when installed, fronts both the host compiler and devkitA64's: a change to Clearwing.h or
// to a compile definition recompiles all ~2400 generated files, and most of them come back identical.
val ccache: File? = (System.getenv("PATH") ?: "").split(File.pathSeparator).map { File(it, "ccache") }.firstOrNull { it.canExecute() }
val cmakeLauncher: String = if (ccache != null) "-DCMAKE_C_COMPILER_LAUNCHER=${ccache.absolutePath} -DCMAKE_CXX_COMPILER_LAUNCHER=${ccache.absolutePath}" else ""

// -Pwormhole.runtimeChecks=false compiles the transpiled code without Clearwing's null / cast /
// array-bounds checks and line-number bookkeeping (CMake option WORMHOLE_RUNTIME_CHECKS; the
// runtime patch below makes the macros honour it). Faster, but a Java null dereference then
// crashes instead of throwing. Measure before changing the default.
val runtimeChecks: String = if (providers.gradleProperty("wormhole.runtimeChecks").getOrElse("true") == "false") "OFF" else "ON"
val cmakeOptions: String = "$cmakeLauncher -DWORMHOLE_RUNTIME_CHECKS=$runtimeChecks"

val runDesktop by tasks.registering {
    group = "switch"
    description = "Build the transpiled project for the host (SDL2 + OpenGL) and run it"
    dependsOn(transpile)
    doLast {
        bash(cppDir, "cmake -S . -B $desktopBuildDir -G Ninja -DCMAKE_BUILD_TYPE=$desktopBuildType $cmakeOptions && cmake --build $desktopBuildDir -j8")
        bash(cppDir, "./$desktopBuildDir/$appName")
    }
}

val nro by tasks.registering {
    group = "switch"
    description = "Build the Nintendo Switch homebrew NRO with devkitA64"
    dependsOn(transpile)
    doLast {
        // nx_create_nro does not depend on the romfs files: without this, a build where only romfs
        // changed (version.txt is rewritten every time) would keep the previous NRO.
        File(cppDir, "build-switch/$nroName.nro").delete()
        bash(
            cppDir,
            "cmake -S . -B build-switch -G Ninja -DCMAKE_BUILD_TYPE=Release -DWORMHOLE_NRO_NAME=$nroName $cmakeOptions --toolchain $devkitPro/cmake/Switch.cmake && cmake --build build-switch -j8",
            mapOf("DEVKITPRO" to devkitPro, "APP_TITLE" to appTitle, "APP_AUTHOR" to appAuthor, "APP_VERSION" to version.toString()),
        )
        println("NRO: $cppDir/build-switch/$nroName.nro")
    }
}

// Release archive: unzipped at the root of the SD card, it puts the NRO in the folder the game
// reads its data from (sdmc:/switch/wormhole), where the player then copies ftl.dat.
val packageNro by tasks.registering(Zip::class) {
    group = "switch"
    description = "Zip the NRO with the player notices for a release"
    dependsOn(nro)
    archiveFileName.set("$nroName-$version.zip")
    destinationDirectory.set(file("$buildRoot/release"))
    from(File(cppDir, "build-switch/$nroName.nro")) { into("switch/wormhole") }
    from(rootProject.file("docs/release/README.md"), rootProject.file("docs/release/LISEZMOI.md"), rootProject.file("LICENSE"))
    doFirst {
        val built = File(cppDir, "build-switch/$nroName.nro")
        if (!built.isFile) throw GradleException("$built missing: the nro task did not produce it")
    }
    doLast { println("Release: ${archiveFile.get().asFile}") }
}

val deploy by tasks.registering {
    group = "switch"
    description = "Send the NRO to a Switch running the Homebrew Menu NetLoader (nxlink)"
    dependsOn(nro)
    doLast {
        bash(cppDir, "$devkitPro/tools/bin/nxlink --server build-switch/$nroName.nro")
    }
}

val ryujinx by tasks.registering {
    group = "switch"
    description = "Run the NRO in the Ryujinx emulator (ryujinxPath in local.properties)"
    dependsOn(nro)
    doLast {
        val props = Properties()
        val localProps = rootProject.file("local.properties")
        if (localProps.isFile) localProps.inputStream().use { props.load(it) }
        val exe = props.getProperty("ryujinxPath")
            ?: throw GradleException("Set ryujinxPath in local.properties (path to the Ryujinx executable)")
        val nroPath = File(cppDir, "build-switch/$nroName.nro").absolutePath
        // A Windows Ryujinx (WSL2) needs a Windows path for the NRO.
        val nroArg = if (exe.endsWith(".exe", ignoreCase = true)) "\$(wslpath -w '$nroPath')" else "'$nroPath'"
        bash(cppDir, "'$exe' $nroArg")
    }
}

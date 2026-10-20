import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    kotlin("jvm")
    java
}

// Homebrew metadata (NACP) and the name of the transpiled C++ project / NRO.
val appName = "WormholeNX"
val appTitle = "Wormhole NX"
val appAuthor = "Pocket Wormhole contributors"
version = "0.1.0"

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
            "    }\n" +
            "    running = false;",
        "static void collectionThreadFunc(jcontext ctx) {\n    static std::vector<jobject> collected;\n\n    attachThread(ctx);\n" to
            "#ifdef __SWITCH__\n" +
            "extern \"C\" uint32_t svcSetThreadCoreMask(uint32_t handle, int32_t preferredCore, uint32_t affinityMask);\n" +
            "#endif\n" +
            "static void collectionThreadFunc(jcontext ctx) {\n    static std::vector<jobject> collected;\n\n    attachThread(ctx);\n" +
            "#ifdef __SWITCH__\n" +
            "    // Wormhole NX: libnx starts threads on their creator's core, so freeing a collection's million\n" +
            "    // objects ran time-sliced against the game thread on core 0 and fought it for the allocator\n" +
            "    // lock: a second per frame for minutes after every collection. Core 2 is free for applications.\n" +
            "    svcSetThreadCoreMask(0xFFFF8000u /* CUR_THREAD_HANDLE */, 2, 1u << 2);\n" +
            "#endif\n",
        "                for (jobject obj : collected) {\n" +
        "                    objectsLock.lock();\n" +
        "                    objects->erase(obj);\n" +
        "                    objectsLock.unlock();\n\n" +
        "                    heapUsage -= " to
            "                // Wormhole NX: erase in chunks under one lock each, with a safepoint between chunks. One\n" +
            "                // lock per object crawled against the allocating thread on the Switch (frames of over a\n" +
            "                // second for a minute after each collection) and runGC had to wait for the whole batch.\n" +
            "                // Objects already marked COLLECTED/FINALIZED are skipped by the sweep, so a collection\n" +
            "                // between chunks cannot re-collect them.\n" +
            "                for (size_t chunk = 0; chunk < collected.size(); chunk += 512) {\n" +
            "                    size_t chunkEnd = chunk + 512 < collected.size() ? chunk + 512 : collected.size();\n" +
            "                    objectsLock.lock();\n" +
            "                    for (size_t i = chunk; i < chunkEnd; i++)\n" +
            "                        objects->erase(collected[i]);\n" +
            "                    objectsLock.unlock();\n" +
            "                    SAFEPOINT();\n" +
            "                }\n" +
            "                for (jobject obj : collected) {\n" +
            "                    heapUsage -= ",
    ))
    patchFile(File(srcDir, "Clearwing.h"), listOf(
        "    assertm(frameRef->exceptionFrameDepth == 0, \"Exception frame was not popped\");" to
            "    frameRef->exceptionFrameDepth = 0; // Wormhole NX: a try block that returns leaves its frame pushed (docs/RUNTIME_GAPS.md)",
        "    assertm(ctx->frames[ctx->stackDepth - 1].exceptionFrameDepth == 0, \"Exception frame was not popped\");" to
            "    ctx->frames[ctx->stackDepth - 1].exceptionFrameDepth = 0; // Wormhole NX: see pushStackFrame",
    ))
}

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
        copy { from("CMakeLists.txt", "icon.jpg"); into(distDir) }
        copy { from("tools"); into(File(distDir, "tools")) }
        copy { from("src/main/romfs"); into(File(distDir, "romfs")) }
        // Engine resources (shaders, baked data, fonts, XML) -> romfs:/resources/**
        copy { from(rootProject.file("engine/src/main/resources")); into(File(distDir, "romfs/resources")) }
        File(distDir, "romfs").mkdirs()
        File(distDir, "romfs/version.txt").writeText("$appName $version\n")
        cppDir.mkdirs()
        // --checksum: only files whose content changed are rewritten, so CMake rebuilds incrementally.
        bash(distDir.parentFile, "rsync -crh --delete --checksum --exclude '/build-*' --exclude '/sdmc' --exclude '/*.log' '${distDir.absolutePath}/' '${cppDir.absolutePath}/'")
    }
}

// -Pwormhole.desktopBuildType=Release builds an optimised host binary in build-desktop-release (for
// timings comparable to the Release NRO); the default Debug build keeps asserts and symbols.
val desktopBuildType: String = providers.gradleProperty("wormhole.desktopBuildType").getOrElse("Debug")
val desktopBuildDir: String = if (desktopBuildType == "Debug") "build-desktop" else "build-desktop-${desktopBuildType.lowercase()}"

val runDesktop by tasks.registering {
    group = "switch"
    description = "Build the transpiled project for the host (SDL2 + OpenGL) and run it"
    dependsOn(transpile)
    doLast {
        bash(cppDir, "cmake -S . -B $desktopBuildDir -G Ninja -DCMAKE_BUILD_TYPE=$desktopBuildType && cmake --build $desktopBuildDir -j8")
        bash(cppDir, "./$desktopBuildDir/$appName")
    }
}

val nro by tasks.registering {
    group = "switch"
    description = "Build the Nintendo Switch homebrew NRO with devkitA64"
    dependsOn(transpile)
    doLast {
        bash(
            cppDir,
            "cmake -S . -B build-switch -G Ninja -DCMAKE_BUILD_TYPE=Release --toolchain $devkitPro/cmake/Switch.cmake && cmake --build build-switch -j8",
            mapOf("DEVKITPRO" to devkitPro, "APP_TITLE" to appTitle, "APP_AUTHOR" to appAuthor, "APP_VERSION" to version.toString()),
        )
        println("NRO: $cppDir/build-switch/$appName.nro")
    }
}

val deploy by tasks.registering {
    group = "switch"
    description = "Send the NRO to a Switch running the Homebrew Menu NetLoader (nxlink)"
    dependsOn(nro)
    doLast {
        bash(cppDir, "$devkitPro/tools/bin/nxlink --server build-switch/$appName.nro")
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
        val nroPath = File(cppDir, "build-switch/$appName.nro").absolutePath
        // A Windows Ryujinx (WSL2) needs a Windows path for the NRO.
        val nroArg = if (exe.endsWith(".exe", ignoreCase = true)) "\$(wslpath -w '$nroPath')" else "'$nroPath'"
        bash(cppDir, "'$exe' $nroArg")
    }
}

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
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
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
        val classDirs = sourceSets.main.get().output.classesDirs.files.filter { it.isDirectory }
        val libs = configurations.runtimeClasspath.get().files.filter { it.isFile }
        val injars = (classDirs + libs).joinToString(File.pathSeparator) { it.absolutePath + "(!META-INF/**)" }
        // jdk-extras goes first so its overrides shadow the bundled runtime classes; it is a library
        // here (never shrunk) and is handed to the transpiler as a second --input below.
        val libraryjars = listOf(jdkExtrasJar(), clearwingRuntime.singleFile).joinToString(File.pathSeparator) { it.absolutePath }
        args(
            "@" + file("proguard.pro").absolutePath,
            "-injars", injars,
            "-outjars", shrunkJar.get().asFile.absolutePath,
            "-libraryjars", libraryjars,
        )
    }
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
                "--source", file("src/main/java").absolutePath,
                "--config", file("switch.json").absolutePath,
            ))
        }
        copy { from("src/main/cpp"); into(File(distDir, "src/native")) }
        copy { from("CMakeLists.txt", "icon.jpg"); into(distDir) }
        copy { from("src/main/romfs"); into(File(distDir, "romfs")) }
        File(distDir, "romfs").mkdirs()
        File(distDir, "romfs/version.txt").writeText("$appName $version\n")
        cppDir.mkdirs()
        // --checksum: only files whose content changed are rewritten, so CMake rebuilds incrementally.
        bash(distDir.parentFile, "rsync -crh --delete --checksum --exclude '/build-*' '${distDir.absolutePath}/' '${cppDir.absolutePath}/'")
    }
}

val runDesktop by tasks.registering {
    group = "switch"
    description = "Build the transpiled project for the host (SDL2 + OpenGL) and run it"
    dependsOn(transpile)
    doLast {
        bash(cppDir, "cmake -S . -B build-desktop -G Ninja -DCMAKE_BUILD_TYPE=Debug && cmake --build build-desktop -j8")
        bash(cppDir, "./build-desktop/$appName")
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

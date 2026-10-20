import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Project Wormhole engine (xyz.znix.xftl), Slipstream (net.vhati) and the Slick2D decoders as a
// plain JVM library. Platform layers (app/ for Android, switch/ for the Switch) provide the
// org.lwjgl.* bindings, PlatformSpecific, the image decoder and the XML parser factory.
plugins {
    kotlin("jvm")
    java
}

val buildRoot: String = providers.gradleProperty("wormhole.buildRoot")
    .orElse(System.getProperty("user.home") + "/build/FTL_switch").get()
layout.buildDirectory.set(file("$buildRoot/gradle/engine"))

dependencies {
    // XML parsing (engine + Slipstream)
    api("org.jdom:jdom2:2.0.6.1")
    // jorbis/jogg classes (minus the engine's patched VorbisFile, compiled from sources in-tree)
    api(files("libs/jorbis-core.jar"))
    // @NotNull/@Nullable annotations used in engine sources
    implementation("org.jetbrains:annotations:24.0.1")
    // Slipstream logging: API at compile time only. Android adds slf4j-api + a binding, the Switch
    // build ships a two-class stand-in (switch/src/main/java/org/slf4j).
    compileOnly("org.slf4j:slf4j-api:1.7.25")
    testRuntimeOnly("org.slf4j:slf4j-api:1.7.25")
    implementation(kotlin("stdlib"))
    // LWJGL is an API contract only: Android ships GLES/SoftAL shims, the Switch native bindings.
    compileOnly(platform("org.lwjgl:lwjgl-bom:3.3.2"))
    compileOnly("org.lwjgl:lwjgl")
    compileOnly("org.lwjgl:lwjgl-opengl")
    compileOnly("org.lwjgl:lwjgl-openal")
    compileOnly("org.lwjgl:lwjgl-glfw")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    // The Switch XML stack, exercised on the JVM against the real game data: only the kXML2 bridge
    // classes of jdk-extras (its java.* overrides would shadow the JDK on the compile classpath).
    testImplementation(project(path = ":jdk-extras", configuration = "jvmBridge"))
    testImplementation("net.sf.kxml:kxml2:2.3.0")
}

sourceSets {
    main {
        // Slipstream's catalog / auto-update readers need Jackson and nothing in the game uses them.
        java.exclude("net/vhati/modmanager/json/**")
    }
    test {
        kotlin.srcDir("../tests/engine/kotlin")
        resources.srcDir("../tests/engine/resources")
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
        // Same bytecode constraints as switch/: no invokedynamic beyond what Clearwing supports.
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-XDstringConcat=inline")
    options.encoding = "UTF-8"
}

tasks.withType<Test>().configureEach {
    // The engine tests read the Steam ftl.dat when FTL_DAT (or the Windows Steam default) exists.
    systemProperty("ftl.dat", System.getenv("FTL_DAT") ?: "/mnt/c/Program Files (x86)/Steam/steamapps/common/FTL Faster Than Light/ftl.dat")
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = true }
}

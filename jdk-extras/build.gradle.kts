// JDK classes missing from (or incomplete in) the Clearwing VM runtime. Compiled exactly like that
// runtime (Java 8 class files, java.* packages allowed in classpath mode) against the runtime
// itself as the boot class path, so nothing here can reference an API the Switch will not have.
// The classes are fed to the transpiler as --input, where they override the bundled versions.
plugins {
    java
}

val transpiler: Configuration by configurations.creating { isTransitive = false }
// Consumed by :switch (ProGuard -libraryjars and the transpiler input).
val clearwingRuntime: Configuration by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
}

dependencies {
    transpiler("com.thelogicmaster.clearwing-vm:transpiler:v3.1.3")
}

val buildRoot: String = providers.gradleProperty("wormhole.buildRoot")
    .orElse(System.getProperty("user.home") + "/build/FTL_switch").get()
layout.buildDirectory.set(file("$buildRoot/gradle/jdk-extras"))

val extractClearwingRuntime by tasks.registering(Jar::class) {
    group = "switch"
    description = "Extract the Clearwing java.* runtime classes from the transpiler fat jar"
    archiveFileName.set("clearwing-runtime.jar")
    destinationDirectory.set(layout.buildDirectory)
    from(zipTree(transpiler.singleFile)) { include("java/**", "regexodus/**") }
}

artifacts {
    add(clearwingRuntime.name, extractClearwingRuntime)
}

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

tasks.withType<JavaCompile>().configureEach {
    dependsOn(extractClearwingRuntime)
    options.release.set(null as Int?)
    options.compilerArgs.addAll(listOf(
        "-Xbootclasspath:" + extractClearwingRuntime.get().archiveFile.get().asFile.absolutePath,
        "-Xlint:-options",
    ))
}

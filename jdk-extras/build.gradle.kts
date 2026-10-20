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
    // Compile-time only: the Switch XML stack (SAX interfaces here + kXML2/XmlPull jars) and the
    // JDOM factory interface implemented by the kXML2 bridge. Shipped through :switch.
    compileOnly("org.jdom:jdom2:2.0.6.1")
    compileOnly("net.sf.kxml:kxml2:2.3.0")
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

// Consumed by :engine tests: the kXML2 SAX bridge alone. The java.* / javax.* / org.xml.sax
// overrides must stay off a JVM compile classpath, where they would shadow the real JDK classes.
val jvmBridge: Configuration by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
}

val jvmBridgeJar by tasks.registering(Jar::class) {
    description = "kXML2 SAX bridge classes only, loadable on a real JVM"
    archiveClassifier.set("jvm")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    from(sourceSets.main.get().output) { include("com/pocketwormhole/**") }
}

artifacts {
    add(clearwingRuntime.name, extractClearwingRuntime)
    add(jvmBridge.name, jvmBridgeJar)
}

// javac resolves java.* types from the boot class path before the sources being compiled, so the
// compile-time runtime jar must not contain the classes this module overrides.
val overriddenClasses: List<String> = fileTree("src/main/java") {
    include("java/**/*.java", "javax/**/*.java")
}.files.map { file ->
    file.relativeTo(file("src/main/java")).path.replace(File.separatorChar, '/').removeSuffix(".java")
}

val clearwingRuntimeForCompile by tasks.registering(Jar::class) {
    description = "Clearwing runtime minus the classes overridden here (javac boot class path)"
    archiveFileName.set("clearwing-runtime-compile.jar")
    destinationDirectory.set(layout.buildDirectory)
    from(zipTree(transpiler.singleFile)) {
        include("java/**", "regexodus/**")
        exclude { element ->
            val path = element.path
            overriddenClasses.any { cls -> path == "$cls.class" || path.startsWith("$cls$") }
        }
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

tasks.withType<JavaCompile>().configureEach {
    dependsOn(clearwingRuntimeForCompile)
    options.release.set(null as Int?)
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf(
        "-Xbootclasspath:" + clearwingRuntimeForCompile.get().archiveFile.get().asFile.absolutePath,
        "-Xlint:-options",
    ))
}

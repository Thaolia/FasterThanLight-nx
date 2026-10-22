// Host-only tooling: turns a community translation (a Slipstream .ftl mod) into a clean
// translate_<lang>.ftl that the Switch app loads like any other mod. It reuses the engine's own
// SlipstreamPatcher, so the XML it reads is exactly what the game would read.
plugins {
    kotlin("jvm")
}

val buildRoot: String = providers.gradleProperty("wormhole.buildRoot")
    .orElse(System.getProperty("user.home") + "/build/FTL_switch").get()
layout.buildDirectory.set(file("$buildRoot/gradle/l10n"))

val defaultFtlDat = "/mnt/c/Program Files (x86)/Steam/steamapps/common/FTL Faster Than Light/ftl.dat"

dependencies {
    implementation(project(":engine"))
    implementation(kotlin("stdlib"))
    // Slipstream's XMLPatcher logs through slf4j; the engine only has the API at compile time.
    runtimeOnly("org.slf4j:slf4j-api:1.7.25")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

sourceSets {
    test {
        kotlin.srcDir("../tests/l10n/kotlin")
    }
}

// Slipstream's wrapper parser decodes mod XML with the JVM default charset: pin it to UTF-8 or the
// accents of a translation come out as mojibake (the tool also refuses to run otherwise).
val utf8 = listOf("-Dfile.encoding=UTF-8")

tasks.withType<Test>().configureEach {
    jvmArgs(utf8)
    systemProperty("ftl.dat", System.getenv("FTL_DAT") ?: defaultFtlDat)
    // The lint test compares the file list with the engine source.
    systemProperty("engine.src", rootProject.file("engine/src/main/java").absolutePath)
    // The test on the real community translation skips when it is not there.
    systemProperty("l10n.sources", rootProject.file("l10n/sources").absolutePath)
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = true }
}

fun JavaExec.configureTool(main: String) {
    group = "l10n"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set(main)
    jvmArgs(utf8)
}

// ./gradlew :l10n:buildTranslation -Plang=fr -Psource=l10n/sources/<mod>.ftl [-Pdat=...] [-Pout=...]
tasks.register<JavaExec>("buildTranslation") {
    description = "Builds translate_<lang>.ftl from a community translation mod (-Plang, -Psource)"
    configureTool("com.pocketwormhole.l10n.BuildTranslationKt")
    doFirst {
        val lang = providers.gradleProperty("lang").orNull ?: error("Missing -Plang=<code>, e.g. fr")
        val sources = providers.gradleProperty("source").orNull ?: error("Missing -Psource=<mod .ftl or dir>[,<more>]")
        val dat = providers.gradleProperty("dat").orElse(System.getenv("FTL_DAT") ?: defaultFtlDat).get()
        val out = providers.gradleProperty("out").orNull ?: "$buildRoot/l10n/translate_$lang.ftl"
        args(
            "--lang", lang,
            "--dat", dat,
            "--out", rootProject.file(out).absolutePath,
            *sources.split(',').flatMap { listOf("--source", rootProject.file(it.trim()).absolutePath) }.toTypedArray()
        )
    }
}

// ./gradlew :l10n:verifyTranslation -Plang=fr [-Pmod=<translate_fr.ftl>] [-Pdat=...]
tasks.register<JavaExec>("verifyTranslation") {
    description = "Loads ftl.dat + translate_<lang>.ftl through the engine and checks the result (-Plang)"
    configureTool("com.pocketwormhole.l10n.VerifyTranslationKt")
    doFirst {
        val lang = providers.gradleProperty("lang").orNull ?: error("Missing -Plang=<code>, e.g. fr")
        val dat = providers.gradleProperty("dat").orElse(System.getenv("FTL_DAT") ?: defaultFtlDat).get()
        val mod = providers.gradleProperty("mod").orElse("$buildRoot/l10n/translate_$lang.ftl").get()
        args("--lang", lang, "--dat", dat, "--mod", rootProject.file(mod).absolutePath)
    }
}

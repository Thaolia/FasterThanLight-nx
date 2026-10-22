pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Clearwing VM transpiler (Java bytecode -> C++) is published on JitPack
        maven("https://jitpack.io")
    }
}
rootProject.name = "PocketWormhole"

// Nintendo Switch homebrew port (Clearwing VM transpile -> devkitA64 -> NRO)
// Project Wormhole engine as a plain JVM library (shared by the Android and Switch ports)
include(":engine")
include(":jdk-extras")
include(":switch")
// Host-only tooling that builds the translation mods (translate_<lang>.ftl); never shipped in the NRO
include(":l10n")

// The upstream Android port needs an Android SDK; opt in with -PincludeAndroid=true
if (providers.gradleProperty("includeAndroid").orNull == "true") {
    include(":app")
}

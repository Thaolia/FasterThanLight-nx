plugins {
    id("com.android.application") version "8.2.2"
    id("org.jetbrains.kotlin.android") version "1.9.10"
}

android {
    namespace = "com.pocketwormhole.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.pocketwormhole.android"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "0.2.7"
    }

    // Release signing is opt-in via Gradle properties (kept out of the repo):
    //   pocketwormhole.storeFile / .storePassword / .keyAlias / .keyPassword
    // e.g. in ~/.gradle/gradle.properties. Without them, release builds are
    // unsigned.
    val ksFilePath: String? = findProperty("pocketwormhole.storeFile") as String?

    signingConfigs {
        if (ksFilePath != null) {
            create("release") {
                storeFile = file(ksFilePath)
                storePassword = findProperty("pocketwormhole.storePassword") as String?
                keyAlias = findProperty("pocketwormhole.keyAlias") as String? ?: "pocketwormhole"
                keyPassword = findProperty("pocketwormhole.keyPassword") as String?
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (ksFilePath != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    packaging {
        resources {
            excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }
}

dependencies {
    // Engine, Slipstream, decoders, JDOM and jorbis come from the shared engine module;
    // this module adds the Android shims for org.lwjgl.* and the activity.
    implementation(project(":engine"))
    // SLF4J API + binding for Slipstream's logging (compileOnly in :engine)
    implementation("org.slf4j:slf4j-api:1.7.25")
    implementation("org.slf4j:slf4j-jdk14:1.7.25")
}

// The engine's resources (shaders, baked data, fonts, XML) are packaged as Android assets under
// assets/resources/, where MainActivity's XftlResources opener expects them.
val stageEngineAssets by tasks.registering(Copy::class) {
    from(rootProject.file("engine/src/main/resources"))
    into(layout.buildDirectory.dir("engine-assets/resources"))
}
android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("engine-assets"))
tasks.named("preBuild") { dependsOn(stageEngineAssets) }

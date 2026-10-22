package com.pocketwormhole.l10n

import xyz.znix.xftl.sys.PlatformSpecific
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path

/**
 * Runs [block] with the minimal PlatformSpecific the engine's loaders need on a plain JVM, with a
 * throw-away save directory (the patched-XML cache lands there).
 */
fun <T> withHeadlessPlatform(block: () -> T): T {
    // Slipstream's wrapper parser decodes mod files with the default charset (build.gradle.kts
    // passes -Dfile.encoding=UTF-8): any other charset would silently corrupt every accent.
    check(Charset.defaultCharset() == Charsets.UTF_8) {
        "Default charset is ${Charset.defaultCharset()}, run the JVM with -Dfile.encoding=UTF-8"
    }

    val saveDir = Files.createTempDirectory("wormhole-l10n")
    PlatformSpecific.install(object : PlatformSpecific() {
        override val saveGamePath: Path get() = saveDir
        override fun findRunningInstanceDat(): Path? = null
    })
    try {
        return block()
    } finally {
        saveDir.toFile().deleteRecursively()
    }
}

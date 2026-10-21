package xyz.znix.xftl

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Source lint for APIs the Clearwing runtime cannot run (docs/RUNTIME_GAPS.md): the JVM happily
 * compiles and runs them, so only a scan of the engine sources keeps them out.
 */
class RuntimeGapLintTest {
    // Kotlin's isBlank()/strip() are stdlib extensions and fine; only Java's String methods are gaps.
    private val forbiddenKotlin = mapOf(
        "toFloatOrNull(" to "kotlin-stdlib compiles a \\p{Digit} regex RegExodus rejects; use String.parseFloatOrNull()",
        "toDoubleOrNull(" to "same regex as toFloatOrNull; parse with toDouble() in a try",
    )
    private val forbiddenJava = mapOf(
        ".isBlank()" to "String.isBlank is Java 11; use trim().isEmpty()",
        ".strip()" to "String.strip is Java 11; use trim()",
    )

    @Test
    fun engineSourcesAvoidKnownRuntimeGaps() {
        val root = File("../engine/src/main/java/xyz/znix/xftl")
        val hits = root.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .flatMap { file ->
                val forbidden = if (file.extension == "kt") forbiddenKotlin else forbiddenJava
                file.readLines().withIndex().flatMap { (i, line) ->
                    forbidden.keys.filter { line.contains(it) && !line.trimStart().startsWith("*") && !line.trimStart().startsWith("//") }
                        .map { "${file.relativeTo(root)}:${i + 1}: $it (${forbidden[it]})" }
                }
            }
            .toList()
        assertEquals("engine sources use runtime-gap APIs:\n" + hits.joinToString("\n"), 0, hits.size)
    }
}

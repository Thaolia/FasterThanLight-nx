package com.pocketwormhole.l10n

import java.io.File

fun main(args: Array<String>) {
    val options = Options.parse(args)
    val result = withHeadlessPlatform { Verifier.verify(File(options.one("dat")), File(options.one("mod"))) }

    println(result.summary)
    if (result.englishLeft.isNotEmpty()) {
        println("Events with texts still in English:")
        result.englishLeft.forEach { println("  $it") }
    }
    result.problems.take(MAX_PROBLEMS).forEach { println("PROBLEM: $it") }
    check(result.problems.isEmpty()) { "${result.problems.size} problem(s) in ${options.one("mod")}" }
}

private const val MAX_PROBLEMS = 50

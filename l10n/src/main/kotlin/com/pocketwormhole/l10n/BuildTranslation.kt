package com.pocketwormhole.l10n

import java.io.File

fun main(args: Array<String>) {
    val options = Options.parse(args)
    val lang = options.one("lang")
    val out = File(options.one("out"))
    val sources = options.all("source").map(::File)
    require(sources.isNotEmpty()) { "Expected at least one --source" }

    val report = withHeadlessPlatform { TranslationPipeline(File(options.one("dat"))).build(sources, out) }

    print(report.render())
    println("Wrote $out")
    println("Install: copy it to sdmc:/switch/wormhole/ProjectWormhole/mods/ and put '${out.name}' on the")
    println("FIRST line of mods/order.txt (a later mod that patches the same text files then still applies).")
    println("Language: $lang")
}

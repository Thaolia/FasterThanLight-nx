package com.pocketwormhole.l10n

/** `--name value` arguments; a name may repeat. */
class Options(private val values: Map<String, List<String>>) {
    fun all(name: String): List<String> = values[name] ?: emptyList()

    fun one(name: String): String = all(name).singleOrNull() ?: error("Expected exactly one --$name")

    companion object {
        fun parse(args: Array<String>): Options {
            require(args.size % 2 == 0) { "Arguments come as --name value pairs: ${args.toList()}" }
            val values = LinkedHashMap<String, MutableList<String>>()
            for (i in args.indices step 2) {
                require(args[i].startsWith("--")) { "Expected --name, got '${args[i]}'" }
                values.getOrPut(args[i].removePrefix("--")) { ArrayList() }.add(args[i + 1])
            }
            return Options(values)
        }
    }
}

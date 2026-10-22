package com.pocketwormhole.l10n

/**
 * The game substitutes `\1`, `\2`... with runtime values (see `replaceArg` in the engine), so a
 * translation that drops or duplicates one shows a broken sentence. `\n` line breaks are not
 * checked: a translation may legitimately wrap its lines differently.
 */
object TokenCheck {
    private val argument = Regex("""\\[0-9]""")

    fun arguments(text: String): List<String> = argument.findAll(text).map { it.value }.sorted().toList()

    fun sameArguments(english: String, translated: String): Boolean =
        arguments(english) == arguments(translated)
}

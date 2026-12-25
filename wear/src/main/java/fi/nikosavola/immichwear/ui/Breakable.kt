package fi.nikosavola.immichwear.ui

private val BREAK_AFTER = Regex("[@._]")

/** Lets a long address or file name wrap after its parts instead of inside a word. */
fun breakable(text: String): String = text.replace(BREAK_AFTER, "$0\u200B")

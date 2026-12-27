package fi.nikosavola.immichwear.ui

private val BREAK_AFTER = Regex("[@._]")

/** Lets a long address or file name wrap after its parts instead of inside a word. */
fun breakable(text: String): String = text.replace(BREAK_AFTER, "$0\u200B")

/** Keeps a number and its unit on one line, with a no-break space and a word joiner. */
fun unbreakable(text: String): String = text.replace(' ', '\u00A0').replace("/", "/\u2060")

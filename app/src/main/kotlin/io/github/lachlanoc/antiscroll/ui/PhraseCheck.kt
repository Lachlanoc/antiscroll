package io.github.lachlanoc.antiscroll.ui

/** Longer than nearly any single word a keyboard inserts at once by swipe typing or suggestions. */
private const val MAX_INSERT_LENGTH = 24

/**
 * True if one edit inserted more than a word. Keyboards can paste from their own clipboard panel,
 * which looks the same to the app as typing, so blocking the system clipboard is not enough.
 */
fun looksLikePaste(old: String, new: String): Boolean {
    val prefix = old.commonPrefixWith(new).length
    val suffix = old.drop(prefix).commonSuffixWith(new.drop(prefix)).length
    val inserted = new.substring(prefix, new.length - suffix).trim()
    return inserted.length > MAX_INSERT_LENGTH || inserted.any(Char::isWhitespace)
}

/** Exact, except for things a keyboard may change by itself: curly quotes and extra spaces. */
fun phraseMatches(expected: String, typed: String): Boolean = normalize(expected) == normalize(typed)

private fun normalize(text: String) = text
    .replace('\u2018', '\'').replace('\u2019', '\'')
    .replace('\u201C', '"').replace('\u201D', '"')
    .replace(Regex("\\s+"), " ")
    .trim()

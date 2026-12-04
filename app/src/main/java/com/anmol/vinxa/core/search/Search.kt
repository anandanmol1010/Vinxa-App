package com.anmol.vinxa.core.search

/**
 * Builds a parameterized LIKE pattern for [com.anmol.vinxa.core.database.MeetingDao.search] with `\`
 * as the escape character, so `%`, `_` and `\` typed by the user match literally.
 * SQLite LIKE is case-insensitive only for ASCII; Devanagari has no case, so Hindi matches exactly.
 */
fun likePattern(query: String): String {
    val escaped = buildString(query.length + 2) {
        for (c in query) {
            if (c == '\\' || c == '%' || c == '_') append('\\')
            append(c)
        }
    }
    return "%$escaped%"
}

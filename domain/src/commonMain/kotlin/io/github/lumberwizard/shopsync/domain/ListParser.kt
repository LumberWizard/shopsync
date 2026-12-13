package io.github.lumberwizard.shopsync.domain

import io.github.lumberwizard.shopsync.domain.schema.ListLimits

/**
 * Turns pasted or shared text ("milk, 2 bread and eggs", a WhatsApp list, a checklist from a notes app) into list
 * entries. Hebrew and English. Recipe ingredient lines (units, "chopped") are a later, separate parser.
 */
object ListParser {
    data class Entry(
        val name: String,
        val qty: Double? = null,
    )

    private val pieceSeparators = Regex("""[\n\r,;،•·]+""")
    private val andSeparator = Regex("""\s+(?:and|&|\+)\s+""", RegexOption.IGNORE_CASE)

    /** A standalone Hebrew "ו" ("and") between words. */
    private val standaloneVav = Regex("""\s+ו\s+""")

    /** "ו" glued to the next word ("חלב ולחם"), split off only when it plausibly means "and". */
    private val gluedVav = Regex("""\s+ו(?=\p{L}{2,})""")

    /** List markers: bullets, "1." or "1)" numbering, and checkboxes from notes apps. */
    private val marker = Regex("""^\s*(?:[-*–—>☐☑✓✔✅⬜▢□]+\s*|\d{1,2}[.)]\s+|\[[ xX✓✔]?\]\s*)+""")
    private const val NUMBER = """(\d+(?:[.,]\d+)?|[½¼¾⅓⅔])"""

    /** "2 milk", "2x milk"; not "7up" or "1% milk". */
    private val leadingQty = Regex("""^$NUMBER(?:\s*[xX×*]\s*|\s+)(?=\S)""")
    private val trailingQty = Regex("""\s*(?:[xX×*]\s*$NUMBER|\($NUMBER\))$""")
    private val trailingTimes = Regex("""\s+$NUMBER\s*[xX×*]$""")
    private val stray = Regex("""^[\s.,;:!?*•·\-–—]+|[\s.,;:!?*•·\-–—]+$""")
    private val whitespace = Regex("""\s+""")

    private val fractions = mapOf("½" to 0.5, "¼" to 0.25, "¾" to 0.75, "⅓" to 1.0 / 3, "⅔" to 2.0 / 3)

    /**
     * Common shopping words that start with ו, so "ו" in front of them is part of the word, not "and":
     * "קרם וניל" stays one entry while "חלב ולחם" becomes two.
     */
    private val vavWords =
        setOf(
            "וניל",
            "ופל",
            "ופלים",
            "וופל",
            "וופלים",
            "וודקה",
            "ויסקי",
            "וויסקי",
            "ויטמין",
            "ויטמינים",
            "ורד",
            "ורדים",
            "וזלין",
            "ואקום",
            "וקום",
            "ווק",
            "וינגרט",
            "ויניגרט",
            "ורוד",
            "ורודה",
            "ורודים",
        ).map(NameKey::of).toSet()

    /**
     * Entries in order, duplicates merged (quantities added up). [isKnown] says whether a name is already in the
     * household's catalog; it helps decide whether a glued "ו" means "and".
     */
    fun parse(text: String, isKnown: (String) -> Boolean = { false }): List<Entry> {
        val entries =
            text
                .split(pieceSeparators)
                .flatMap { it.split(andSeparator) }
                .flatMap { it.split(standaloneVav) }
                .flatMap { splitGluedVav(it, isKnown) }
                .mapNotNull(::entry)
        return merge(entries)
    }

    private fun splitGluedVav(piece: String, isKnown: (String) -> Boolean): List<String> {
        val trimmed = piece.trim()
        if (isKnown(trimmed)) return listOf(trimmed)
        val parts = mutableListOf<String>()
        var start = 0
        for (match in gluedVav.findAll(trimmed)) {
            val rest = trimmed.substring(match.range.last + 1)
            val nextWord = rest.substringBefore(' ')
            val meansAnd =
                isKnown(rest.trim()) || isKnown(nextWord) ||
                    (NameKey.of("ו$nextWord") !in vavWords && !isKnown("ו$nextWord"))
            if (meansAnd) {
                parts += trimmed.substring(start, match.range.first)
                start = match.range.last + 1
            }
        }
        parts += trimmed.substring(start)
        return parts
    }

    private fun entry(raw: String): Entry? {
        var text = raw.replace(marker, "").trim()
        var qty: Double? = null
        leadingQty.find(text)?.let { match ->
            qty = number(match.groupValues[1])
            text = text.substring(match.range.last + 1)
        }
        if (qty == null) {
            (trailingQty.find(text) ?: trailingTimes.find(text))?.let { match ->
                qty = number(match.groupValues.drop(1).first { it.isNotEmpty() })
                text = text.substring(0, match.range.first)
            }
        }
        val name =
            text
                .replace(stray, "")
                .replace(whitespace, " ")
                .trim()
                .take(ListLimits.ITEM_NAME)
        if (name.isEmpty() || name.none { it.isLetter() }) return null
        return Entry(name, qty?.takeIf { it > 0 })
    }

    private fun number(text: String): Double? = fractions[text] ?: text.replace(',', '.').toDoubleOrNull()

    private fun merge(entries: List<Entry>): List<Entry> {
        val byKey = LinkedHashMap<String, Entry>()
        for (entry in entries) {
            val key = NameKey.of(entry.name)
            val existing = byKey[key]
            byKey[key] =
                when {
                    existing == null -> entry
                    existing.qty != null && entry.qty != null -> existing.copy(qty = existing.qty + entry.qty)
                    else -> existing.copy(qty = existing.qty ?: entry.qty)
                }
        }
        return byKey.values.toList()
    }
}

package io.github.lumberwizard.shopsync.domain

import java.text.Normalizer

/**
 * Normalizes item and store names for matching: case-folded, trimmed, whitespace collapsed, Latin accents
 * removed, Hebrew niqqud/cantillation removed and Hebrew final letters folded to their regular forms.
 */
object NameKey {
    private val combiningMarks = Regex("\\p{Mn}+")
    private val whitespace = Regex("\\s+")
    private val finals = mapOf('ך' to 'כ', 'ם' to 'מ', 'ן' to 'נ', 'ף' to 'פ', 'ץ' to 'צ')

    fun of(name: String): String {
        // NFD splits accented Latin letters; Hebrew points are already separate nonspacing marks (\p{Mn}).
        val stripped = Normalizer.normalize(name, Normalizer.Form.NFD).replace(combiningMarks, "")
        val folded =
            buildString(stripped.length) {
                for (c in stripped.lowercase()) append(finals[c] ?: c)
            }
        return folded.trim().replace(whitespace, " ")
    }
}

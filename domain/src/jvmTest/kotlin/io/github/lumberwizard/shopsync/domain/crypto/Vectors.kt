package io.github.lumberwizard.shopsync.domain.crypto

import java.io.File

/** domain/crypto-vectors.json, which the web app's tests check too. */
object Vectors {
    @Suppress("UNCHECKED_CAST")
    val root: Map<String, Any?> by lazy { Json(File("crypto-vectors.json").readText()).value() as Map<String, Any?> }

    @Suppress("UNCHECKED_CAST")
    fun obj(name: String): Map<String, String> = root.getValue(name) as Map<String, String>

    @Suppress("UNCHECKED_CAST")
    fun list(name: String): List<Map<String, Any?>> = root.getValue(name) as List<Map<String, Any?>>

    fun bytes(text: Any?): ByteArray = checkNotNull(Base64Url.decode(text as String))
}

/** Just enough JSON for the vectors file: objects, arrays, strings and numbers. */
private class Json(
    private val text: String,
) {
    private var at = 0

    fun value(): Any? {
        skip()
        return when (text[at]) {
            '{' -> obj()
            '[' -> array()
            '"' -> string()
            else -> number()
        }
    }

    private fun obj(): Map<String, Any?> =
        buildMap {
            at++
            skip()
            while (text[at] != '}') {
                val key = string()
                skip()
                at++ // ':'
                put(key, value())
                skip()
                if (text[at] == ',') at++
                skip()
            }
            at++
        }

    private fun array(): List<Any?> =
        buildList {
            at++
            skip()
            while (text[at] != ']') {
                add(value())
                skip()
                if (text[at] == ',') at++
                skip()
            }
            at++
        }

    private fun string(): String {
        val out = StringBuilder()
        at++
        while (text[at] != '"') {
            if (text[at] == '\\') {
                at++
                if (text[at] == 'u') {
                    out.append(text.substring(at + 1, at + UNICODE_ESCAPE + 1).toInt(HEX).toChar())
                    at += UNICODE_ESCAPE
                } else {
                    out.append(text[at])
                }
            } else {
                out.append(text[at])
            }
            at++
        }
        at++
        return out.toString()
    }

    private fun number(): Long {
        val start = at
        while (at < text.length && (text[at].isDigit() || text[at] == '-')) at++
        return text.substring(start, at).toLong()
    }

    private companion object {
        const val UNICODE_ESCAPE = 4
        const val HEX = 16
    }

    private fun skip() {
        while (at < text.length && text[at].isWhitespace()) at++
    }
}

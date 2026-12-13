package io.github.lumberwizard.shopsync.domain.crypto

/** RFC 4648 base64url without padding, the encoding of every key and sealed value the apps store or share. */
object Base64Url {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private const val BITS_PER_CHAR = 6
    private const val BITS_PER_BYTE = 8
    private const val CHAR_MASK = 0x3F
    private const val BYTE_MASK = 0xFF
    private const val BUFFER_MASK = 0xFFFF
    private const val CHARS_PER_QUANTUM = 4
    private val lookup = IntArray(128) { -1 }.also { table -> ALPHABET.forEachIndexed { i, c -> table[c.code] = i } }

    fun encode(bytes: ByteArray): String =
        buildString((bytes.size * BITS_PER_BYTE + BITS_PER_CHAR - 1) / BITS_PER_CHAR) {
            var buffer = 0
            var bits = 0
            for (byte in bytes) {
                buffer = (buffer shl BITS_PER_BYTE) or (byte.toInt() and BYTE_MASK)
                bits += BITS_PER_BYTE
                while (bits >= BITS_PER_CHAR) {
                    bits -= BITS_PER_CHAR
                    append(ALPHABET[(buffer shr bits) and CHAR_MASK])
                }
            }
            if (bits > 0) append(ALPHABET[(buffer shl (BITS_PER_CHAR - bits)) and CHAR_MASK])
        }

    /** Null if [text] isn't unpadded base64url, including leftover bits that aren't zero. */
    fun decode(text: String): ByteArray? {
        val values = text.map { c -> if (c.code < lookup.size) lookup[c.code] else -1 }
        if (text.length % CHARS_PER_QUANTUM == 1 || values.any { it < 0 }) return null
        val out = ByteArray(text.length * BITS_PER_CHAR / BITS_PER_BYTE)
        var buffer = 0
        var bits = 0
        var index = 0
        for (value in values) {
            buffer = ((buffer shl BITS_PER_CHAR) or value) and BUFFER_MASK
            bits += BITS_PER_CHAR
            if (bits >= BITS_PER_BYTE) {
                bits -= BITS_PER_BYTE
                out[index++] = (buffer shr bits).toByte()
            }
        }
        return out.takeIf { buffer and ((1 shl bits) - 1) == 0 }
    }
}

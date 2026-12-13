package io.github.lumberwizard.shopsync.domain.crypto

/**
 * Parameters both apps use for keys, so the same code, link or wrapped key works on the phone and in the browser.
 * domain/crypto-vectors.json holds known answers for each.
 */
object KeyParams {
    /**
     * Invite and recovery codes go through PBKDF2-HMAC-SHA256 with this salt and iteration count. The 64-byte result
     * splits into a 32-byte key that wraps the household key and a 32-byte lookup id (the invite's document id), so
     * someone reading the database needs a full derivation per guessed code.
     */
    const val INVITE_SALT: String = "shopsync/1/invite"
    const val INVITE_ITERATIONS: Int = 600_000
    const val INVITE_DERIVED_BYTES: Int = 64

    /** The lookup id: base64url of 32 bytes. */
    const val INVITE_ID_LENGTH: Int = 43

    /** A household key delivered to a member: HKDF-SHA256 over the ECDH (P-256) secret, empty salt, this info. */
    fun memberKeyInfo(householdId: String, uid: String): String = "shopsync/1/keys/$householdId/$uid"
}

/** A household key as a join link carries it in its fragment (`#k=<version>.<base64url key>`). */
data class LinkKey(
    val version: Int,
    val key: ByteArray,
) {
    fun encode(): String = "$version.${Base64Url.encode(key)}"

    override fun equals(other: Any?): Boolean =
        other is LinkKey && version == other.version && key.contentEquals(other.key)

    override fun hashCode(): Int = 31 * version + key.contentHashCode()

    companion object {
        private val pattern = Regex("""([1-9][0-9]{0,8})\.([A-Za-z0-9_-]{43})""")

        fun parse(text: String): LinkKey? {
            val match = pattern.matchEntire(text)
            val key = match?.let { Base64Url.decode(it.groupValues[2]) }?.takeIf { it.size == Envelope.KEY_BYTES }
            return if (match != null && key != null) LinkKey(match.groupValues[1].toInt(), key) else null
        }
    }
}

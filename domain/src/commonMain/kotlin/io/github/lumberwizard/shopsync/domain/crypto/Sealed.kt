package io.github.lumberwizard.shopsync.domain.crypto

/**
 * The stored form of an encrypted value: `e1.<keyVersion>:<base64url(nonce ‖ ciphertext ‖ tag)>`, AES-256-GCM under
 * the household key of that version. The apps do the cryptography; this is the format they share, and that
 * firestore.rules checks.
 */
data class Envelope(
    val keyVersion: Int,
    /** 12-byte nonce, then ciphertext and the 16-byte tag. */
    val payload: ByteArray,
) {
    fun encode(): String = "$PREFIX$keyVersion:${Base64Url.encode(payload)}"

    override fun equals(other: Any?): Boolean =
        other is Envelope && keyVersion == other.keyVersion && payload.contentEquals(other.payload)

    override fun hashCode(): Int = 31 * keyVersion + payload.contentHashCode()

    companion object {
        const val PREFIX: String = "e1."
        const val NONCE_BYTES: Int = 12
        const val TAG_BYTES: Int = 16
        const val KEY_BYTES: Int = 32
        private val pattern = Regex("""e1\.([1-9][0-9]{0,8}):([A-Za-z0-9_-]+)""")

        /** Null for anything that isn't a well-formed envelope, plaintext included. */
        fun parse(value: String): Envelope? {
            val match = pattern.matchEntire(value)
            val payload = match?.let { Base64Url.decode(it.groupValues[2]) }
            val valid = match != null && payload != null && payload.size >= NONCE_BYTES + TAG_BYTES
            return if (valid) Envelope(match.groupValues[1].toInt(), payload) else null
        }

        fun isSealed(value: Any?): Boolean = value is String && value.startsWith(PREFIX)

        /**
         * The longest envelope a value of at most [plainChars] UTF-16 characters can seal to (at most 3 UTF-8 bytes
         * each), with a key version of up to 9 digits. firestore.rules computes the same bound.
         */
        fun maxLength(plainChars: Int): Int {
            val payload = NONCE_BYTES + TAG_BYTES + MAX_UTF8_PER_CHAR * plainChars
            val encoded = (payload * BITS_PER_BYTE + BITS_PER_BASE64_CHAR - 1) / BITS_PER_BASE64_CHAR
            return PREFIX.length + MAX_VERSION_DIGITS + ":".length + encoded
        }

        private const val MAX_UTF8_PER_CHAR = 3
        private const val MAX_VERSION_DIGITS = 9
        private const val BITS_PER_BYTE = 8
        private const val BITS_PER_BASE64_CHAR = 6
    }
}

/**
 * Additional authenticated data: binds a sealed value to its household, document and field, so a value can't be
 * moved elsewhere (another item's name, another household) and still open.
 */
object Aad {
    private const val VERSION = "shopsync/1"

    /** A field of a household document or of a document in one of its subcollections. */
    fun field(householdId: String, collection: String, docId: String, field: String): String =
        "$VERSION/$householdId/$collection/$docId/$field"

    /** A field of the household document itself; map entries are `map.key`, e.g. `members.<uid>`. */
    fun householdField(householdId: String, field: String): String = field(householdId, HOUSEHOLDS, householdId, field)

    /** The household key that an invite carries, wrapped by the invite code. */
    fun inviteKey(inviteId: String): String = "$VERSION/invites/$inviteId/wrappedKey"

    /** The household key delivered to one member's device key, in `households/{hid}/keys/{uid}`. */
    fun memberKey(householdId: String, uid: String): String = "$VERSION/$householdId/keys/$uid/key"

    private const val HOUSEHOLDS = "households"
}

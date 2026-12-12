package io.github.lumberwizard.shopsync.domain.household

import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

/**
 * Household invite and recovery codes: random Crockford base32 (no I, L, O or U, so codes read aloud or typed
 * from a screen aren't ambiguous). Shown in groups of four, e.g. `7KQ2-M9XD-4T1B`.
 */
object InviteCode {
    const val ALPHABET: String = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    /** 60 bits: plenty for a 24-hour code that can't be listed, only fetched by exact value. */
    const val INVITE_LENGTH: Int = 12

    /** 80 bits for the recovery code, which never expires. */
    const val RECOVERY_LENGTH: Int = 16

    private const val GROUP_SIZE = 4
    private val secureRandom: Random = SecureRandom().asKotlinRandom()

    fun newInvite(random: Random = secureRandom): String = generate(INVITE_LENGTH, random)

    fun newRecovery(random: Random = secureRandom): String = generate(RECOVERY_LENGTH, random)

    private fun generate(length: Int, random: Random): String =
        buildString(length) { repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    /**
     * The canonical code for typed or scanned input, or null if it can't be one. Ignores case, spaces and dashes,
     * and reads I and L as 1 and O as 0, as Crockford base32 intends.
     */
    fun normalize(input: String): String? {
        val cleaned =
            input
                .uppercase()
                .filterNot { it == '-' || it.isWhitespace() }
                .map { lookalikes[it] ?: it }
                .joinToString("")
        val validLength = cleaned.length == INVITE_LENGTH || cleaned.length == RECOVERY_LENGTH
        return cleaned.takeIf { validLength && it.all { c -> c in ALPHABET } }
    }

    fun isRecovery(code: String): Boolean = code.length == RECOVERY_LENGTH

    /** Display form: groups of four joined by dashes. */
    fun format(code: String): String = code.chunked(GROUP_SIZE).joinToString("-")

    private val lookalikes = mapOf('I' to '1', 'L' to '1', 'O' to '0')
}

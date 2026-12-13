package io.github.lumberwizard.shopsync.domain.crypto

import io.github.lumberwizard.shopsync.domain.schema.HouseholdFields

/**
 * Seals and opens the household-text fields of documents (see [SealedFields]) with the household keys this device
 * holds. Writes always use the newest key; reads use whichever version a value was sealed with.
 */
class DocCipher(
    private val householdId: String,
    /** Version → household key. */
    private val keys: Map<Int, ByteArray>,
) {
    val currentVersion: Int? = keys.keys.maxOrNull()

    fun canSeal(): Boolean = currentVersion != null

    /** [fields] as written to a household subcollection document, with its text fields sealed. */
    fun sealFields(collection: String, docId: String, fields: Map<String, Any?>): Map<String, Any?> {
        val sealed = SealedFields.of(collection)
        return fields.mapValues { (field, value) ->
            val aad = Aad.field(householdId, collection, docId, field)
            if (field in sealed && value is String) seal(value, aad) else value
        }
    }

    /** [data] with its text fields opened, or null if any can't be (a key this device lacks, or tampering). */
    fun openFields(collection: String, docId: String, data: Map<String, Any?>): Map<String, Any?>? {
        val sealed = SealedFields.of(collection)
        return data.mapValues { (field, value) ->
            if (field in sealed && value != null) {
                open(value, Aad.field(householdId, collection, docId, field)) ?: return null
            } else {
                value
            }
        }
    }

    /**
     * Household document fields with their text sealed: [HouseholdFields.NAME], [HouseholdFields.RECOVERY_CODE], the
     * whole members map, or single `members.<uid>` entries of an update.
     */
    fun sealHousehold(fields: Map<String, Any?>): Map<String, Any?> =
        fields.mapValues { (field, value) ->
            val map = SealedFields.HOUSEHOLD_MAPS.firstOrNull { field.startsWith("$it.") }
            when {
                value is String && (field in SealedFields.HOUSEHOLD || map != null) -> {
                    seal(value, Aad.householdField(householdId, field))
                }

                field in SealedFields.HOUSEHOLD_MAPS && value is Map<*, *> -> {
                    value.entries.associate { (key, entry) ->
                        key to (entry as? String)?.let { seal(it, Aad.householdField(householdId, "$field.$key")) }
                    }
                }

                else -> {
                    value
                }
            }
        }

    /** The household document with its text opened; values that can't be opened become null. */
    fun openHousehold(data: Map<String, Any?>): Map<String, Any?> =
        data.mapValues { (field, value) ->
            when (field) {
                in SealedFields.HOUSEHOLD -> {
                    value?.let { open(it, Aad.householdField(householdId, field)) }
                }

                in SealedFields.HOUSEHOLD_MAPS -> {
                    (value as? Map<*, *>)?.entries?.associate { (key, entry) ->
                        key to entry?.let { open(it, Aad.householdField(householdId, "$field.$key")) }
                    }
                }

                else -> {
                    value
                }
            }
        }

    fun seal(text: String, aad: String): String {
        val version = checkNotNull(currentVersion) { "No household key on this device" }
        return JvmCrypto.sealText(keys.getValue(version), version, text, aad)
    }

    /** Null for plaintext (from before encryption), malformed values and values this device can't open. */
    fun open(value: Any, aad: String): String? {
        val envelope = (value as? String)?.let(Envelope::parse)
        val key = envelope?.let { keys[it.keyVersion] }
        return if (envelope != null && key != null) JvmCrypto.openText(key, envelope, aad) else null
    }

    companion object {
        /** The [HouseholdFields.KEY_CHAIN] entry for [version]: its key sealed under the next version's. */
        fun chainAad(householdId: String, version: Int): String =
            Aad.householdField(householdId, "${HouseholdFields.KEY_CHAIN}.$version")
    }
}

/** Household key bookkeeping that doesn't depend on where keys are stored. */
object KeyChain {
    /**
     * [held] plus every older key the household's [chain] opens from them: from each held version down, as long as
     * the chain has the entry. A new member, or a device that got the current key late, reads old values this way.
     */
    fun extend(householdId: String, held: Map<Int, ByteArray>, chain: Map<Int, String>): Map<Int, ByteArray> {
        val keys = held.toMutableMap()
        for (version in held.keys.sortedDescending()) {
            var v = version
            while (v > 1 && (v - 1) !in keys) {
                keys[v - 1] = openChainEntry(householdId, v - 1, keys.getValue(v), chain[v - 1]) ?: break
                v -= 1
            }
        }
        return keys
    }

    /** Seals [olderKey] under [newerKey], as the [HouseholdFields.KEY_CHAIN] entry for [olderVersion]. */
    fun chainEntry(householdId: String, olderVersion: Int, olderKey: ByteArray, newerKey: ByteArray): String =
        JvmCrypto.seal(newerKey, olderVersion + 1, olderKey, DocCipher.chainAad(householdId, olderVersion))

    private fun openChainEntry(
        householdId: String,
        olderVersion: Int,
        newerKey: ByteArray,
        sealed: String?,
    ): ByteArray? {
        val envelope = sealed?.let(Envelope::parse)?.takeIf { it.keyVersion == olderVersion + 1 }
        return envelope?.let { JvmCrypto.open(newerKey, it, DocCipher.chainAad(householdId, olderVersion)) }
    }

    /** The household key a typed code unwraps from its invite's `wrappedKey`; null if it doesn't open. */
    fun unwrapInvite(secret: InviteSecret, wrappedKey: String): LinkKey? {
        val envelope = Envelope.parse(wrappedKey)
        val key = envelope?.let { JvmCrypto.open(secret.wrapKey, it, Aad.inviteKey(secret.id)) }
        return if (envelope != null && key?.size == Envelope.KEY_BYTES) LinkKey(envelope.keyVersion, key) else null
    }

    fun wrapInvite(secret: InviteSecret, keyVersion: Int, key: ByteArray): String =
        JvmCrypto.seal(secret.wrapKey, keyVersion, key, Aad.inviteKey(secret.id))
}

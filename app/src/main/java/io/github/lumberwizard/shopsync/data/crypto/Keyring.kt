package io.github.lumberwizard.shopsync.data.crypto

import kotlinx.coroutines.flow.Flow
import java.security.KeyPair

/**
 * This device's keys: its ECDH key pair per signed-in user (for receiving household keys) and every household key
 * version it holds. See docs/PLAN.md → "Privacy and encryption".
 */
interface Keyring {
    /** Version → key for [householdId]; emits again whenever a version is added. */
    fun keys(householdId: String): Flow<Map<Int, ByteArray>>

    suspend fun householdKeys(householdId: String): Map<Int, ByteArray>

    /** Stores the versions not held yet; versions already held are never replaced. */
    suspend fun add(householdId: String, keys: Map<Int, ByteArray>)

    /** This device's key pair for [uid], created the first time. */
    suspend fun device(uid: String): KeyPair
}

/** The person's own name, kept on the device: the server has it only sealed, in the household's members. */
interface LocalProfile {
    var displayName: String?
}

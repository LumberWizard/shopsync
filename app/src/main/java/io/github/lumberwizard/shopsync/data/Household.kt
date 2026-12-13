package io.github.lumberwizard.shopsync.data

import io.github.lumberwizard.shopsync.domain.crypto.InviteSecret
import io.github.lumberwizard.shopsync.domain.crypto.LinkKey
import io.github.lumberwizard.shopsync.domain.household.Household
import kotlinx.coroutines.flow.Flow

/** Where the signed-in device stands. Drives the top-level screen choice. */
sealed interface Session {
    data object Loading : Session

    /** Signing in or loading failed, usually because the very first launch is offline. */
    data object Unavailable : Session

    /** [removed] is true when the user was just removed from their household by another member. */
    data class NoHousehold(
        val uid: String,
        val displayName: String?,
        val removed: Boolean = false,
    ) : Session

    /** [Household.locked] is set while this device lacks the household's current key. */
    data class InHousehold(
        val uid: String,
        val displayName: String,
        val household: Household,
    ) : Session
}

/** A code to join with, and the household key when it came in a link's fragment. */
data class JoinRequest(
    val code: String,
    val key: LinkKey? = null,
)

/**
 * A fresh invite. Its link carries [linkKey]; the code alone works only once [typable] (its invite then holds the
 * household key wrapped by the code).
 */
data class Invite(
    val code: String,
    val expiresAtMillis: Long,
    val linkKey: LinkKey? = null,
    val typable: Boolean = false,
    val householdId: String = "",
    val secret: InviteSecret? = null,
)

/** NEEDS_LINK: a typed code whose invite was shared only as a link or QR code, so it holds no key. */
enum class JoinResult { JOINED, INVALID_CODE, NOT_FOUND, EXPIRED, REFUSED, NEEDS_LINK }

/** A server operation failed. Repositories wrap Firebase errors in this so callers needn't know about Firebase. */
open class ServerException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** The server couldn't be reached in time. */
class OfflineException(
    cause: Throwable? = null,
) : ServerException("Server not reachable", cause)

interface AuthRepository {
    /** Returns the anonymous user's uid, signing in first if needed. */
    suspend fun ensureSignedIn(): String
}

interface HouseholdRepository {
    fun session(): Flow<Session>

    suspend fun create(displayName: String, householdName: String)

    suspend fun join(displayName: String, request: JoinRequest): JoinResult

    suspend fun createInvite(householdId: String): Invite

    /** "Show a code to type instead": puts the household key, wrapped by the code, on the invite. */
    suspend fun makeTypable(invite: Invite): Invite

    suspend fun regenerateRecoveryCode(household: Household)

    /** Rotates the household key in the same write, which also replaces the recovery code the member saw. */
    suspend fun removeMember(householdId: String, uid: String)

    /** Asks the remaining members' devices to rotate the key. */
    suspend fun leave(householdId: String)
}

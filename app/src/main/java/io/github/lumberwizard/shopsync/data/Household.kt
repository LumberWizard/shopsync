package io.github.lumberwizard.shopsync.data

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

    data class InHousehold(
        val uid: String,
        val displayName: String,
        val household: Household,
    ) : Session
}

data class Invite(
    val code: String,
    val expiresAtMillis: Long,
)

enum class JoinResult { JOINED, INVALID_CODE, NOT_FOUND, EXPIRED, REFUSED }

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

    suspend fun join(displayName: String, code: String): JoinResult

    suspend fun createInvite(householdId: String): Invite

    suspend fun regenerateRecoveryCode(householdId: String, oldCode: String)

    /** Also replaces the recovery code ([recoveryCode] is the current one), since the removed member has seen it. */
    suspend fun removeMember(householdId: String, uid: String, recoveryCode: String)

    suspend fun leave(householdId: String)
}

package io.github.lumberwizard.shopsync.data

import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import io.github.lumberwizard.shopsync.domain.household.InviteCode
import io.github.lumberwizard.shopsync.domain.schema.Collections
import io.github.lumberwizard.shopsync.domain.schema.HouseholdFields
import io.github.lumberwizard.shopsync.domain.schema.HouseholdSchema
import io.github.lumberwizard.shopsync.domain.schema.InviteFields
import io.github.lumberwizard.shopsync.domain.schema.Limits
import io.github.lumberwizard.shopsync.domain.schema.UserFields
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

@Singleton
class FirebaseAuthRepository
    @Inject
    constructor(
        private val auth: FirebaseAuth,
    ) : AuthRepository {
        override suspend fun ensureSignedIn(): String {
            auth.currentUser?.let { return it.uid }
            val user = withServer { auth.signInAnonymously().await().user }
            return checkNotNull(user) { "Anonymous sign-in returned no user" }.uid
        }
    }

/**
 * Household data in Firestore. Field names and batch shapes must match `firestore.rules`; the rules check, for
 * example, that a join writes the invite code to the user's document in the same batch.
 */
@Singleton
class FirestoreHouseholdRepository
    @Inject
    constructor(
        private val db: FirebaseFirestore,
        private val auth: AuthRepository,
    ) : HouseholdRepository {
        /** Set when another member removed this user; kept until they create or join, so the notice stays up. */
        @Volatile
        private var wasRemoved = false

        @OptIn(ExperimentalCoroutinesApi::class)
        override fun session(): Flow<Session> =
            flow {
                val uid =
                    try {
                        auth.ensureSignedIn()
                    } catch (expected: ServerException) {
                        null
                    }
                if (uid == null) {
                    emit(Session.Unavailable)
                    return@flow
                }
                emitAll(
                    db.userDoc(uid).snapshots().flatMapLatest { user ->
                        val record = HouseholdSchema.user(user.plainData())
                        val name = record.displayName
                        val householdId = record.householdId
                        when {
                            !user.exists() && user.metadata.isFromCache -> {
                                flowOf(Session.Loading)
                            }

                            householdId == null || name == null -> {
                                flowOf(Session.NoHousehold(uid, name, removed = wasRemoved))
                            }

                            else -> {
                                householdSession(uid, name, householdId)
                            }
                        }
                    },
                )
            }

        private fun householdSession(uid: String, name: String, householdId: String): Flow<Session> =
            db
                .householdDoc(householdId)
                .snapshots()
                .map { doc ->
                    val household = HouseholdSchema.household(doc.id, doc.plainData())
                    when {
                        household != null -> Session.InHousehold(uid, name, household)
                        doc.metadata.isFromCache -> Session.Loading
                        else -> Session.NoHousehold(uid, name)
                    }
                }.retryWhen { cause, attempt ->
                    attempt < MAX_LISTEN_RETRIES && cause.isPermissionDenied() && isStillMember(householdId)
                }.catch { e ->
                    if (!e.isPermissionDenied()) throw e
                    // Another member removed us: forget the household so the next launch starts at onboarding.
                    wasRemoved = true
                    db.userDoc(uid).update(UserFields.HOUSEHOLD_ID, null)
                    emit(Session.NoHousehold(uid, name, removed = true))
                }

        /**
         * A refused listener doesn't always mean removal: the listener starts as soon as this device's own create or
         * join is written locally, and can reach the server before that write does. So let pending writes land, then
         * ask the server directly. Offline counts as still a member; the listener retries.
         */
        private suspend fun isStillMember(householdId: String): Boolean =
            try {
                withServer {
                    db.waitForPendingWrites().await()
                    db.householdDoc(householdId).get(Source.SERVER).await()
                }
                true
            } catch (e: ServerException) {
                !e.cause.isPermissionDenied()
            }

        override suspend fun create(displayName: String, householdName: String) {
            val uid = auth.ensureSignedIn()
            val householdId = db.collection(Collections.HOUSEHOLDS).document().id
            val recovery = InviteCode.newRecovery()
            val batch = db.batch()
            batch.set(
                db.householdDoc(householdId),
                mapOf(
                    HouseholdFields.NAME to householdName,
                    HouseholdFields.MEMBER_IDS to listOf(uid),
                    HouseholdFields.MEMBERS to mapOf(uid to displayName),
                    HouseholdFields.CREATED_BY to uid,
                    HouseholdFields.CREATED_AT to FieldValue.serverTimestamp(),
                    HouseholdFields.RECOVERY_CODE to recovery,
                ),
            )
            batch.set(db.inviteDoc(recovery), inviteFields(householdId, uid, expiresAt = null))
            batch.set(
                db.userDoc(uid),
                mapOf(UserFields.DISPLAY_NAME to displayName, UserFields.HOUSEHOLD_ID to householdId),
                SetOptions.merge(),
            )
            withServer { batch.commit().await() }
            wasRemoved = false
        }

        override suspend fun join(displayName: String, code: String): JoinResult {
            val normalized = InviteCode.normalize(code) ?: return JoinResult.INVALID_CODE
            val uid = auth.ensureSignedIn()
            val snapshot = withServer { db.inviteDoc(normalized).get(Source.SERVER).await() }
            val invite = HouseholdSchema.invite(snapshot.plainData())
            val result =
                when {
                    invite == null -> JoinResult.NOT_FOUND
                    invite.isExpired(System.currentTimeMillis()) -> JoinResult.EXPIRED
                    else -> commitJoin(uid, displayName, invite.householdId, normalized)
                }
            return result
        }

        private suspend fun commitJoin(
            uid: String,
            displayName: String,
            householdId: String,
            code: String,
        ): JoinResult {
            val batch = db.batch()
            batch.set(
                db.userDoc(uid),
                mapOf(
                    UserFields.DISPLAY_NAME to displayName,
                    UserFields.HOUSEHOLD_ID to householdId,
                    UserFields.JOINED_WITH to code,
                ),
                SetOptions.merge(),
            )
            batch.update(
                db.householdDoc(householdId),
                mapOf(
                    HouseholdFields.MEMBER_IDS to FieldValue.arrayUnion(uid),
                    "${HouseholdFields.MEMBERS}.$uid" to displayName,
                ),
            )
            return try {
                withServer { batch.commit().await() }
                wasRemoved = false
                JoinResult.JOINED
            } catch (e: ServerException) {
                if (!e.cause.isPermissionDenied()) throw e
                // The server's clock disagreed about expiry, or the invite was revoked meanwhile.
                JoinResult.REFUSED
            }
        }

        override suspend fun createInvite(householdId: String): Invite {
            val uid = auth.ensureSignedIn()
            val code = InviteCode.newInvite()
            val expiresAt = System.currentTimeMillis() + Limits.INVITE_LIFETIME_MILLIS
            withServer { db.inviteDoc(code).set(inviteFields(householdId, uid, Timestamp(Date(expiresAt)))).await() }
            return Invite(code, expiresAt)
        }

        override suspend fun regenerateRecoveryCode(householdId: String, oldCode: String) {
            val uid = auth.ensureSignedIn()
            val batch = db.batch()
            batch.update(db.householdDoc(householdId), replaceRecoveryCode(batch, householdId, uid, oldCode))
            withServer { batch.commit().await() }
        }

        // Every member sees the recovery code, so removing someone without replacing it would let them rejoin.
        override suspend fun removeMember(householdId: String, uid: String, recoveryCode: String) {
            val myUid = auth.ensureSignedIn()
            val batch = db.batch()
            val fields = removalFields(uid) + replaceRecoveryCode(batch, householdId, myUid, recoveryCode)
            batch.update(db.householdDoc(householdId), fields)
            withServer { batch.commit().await() }
        }

        /** Adds the invite swap to [batch]; returns the household field update that goes with it. */
        private fun replaceRecoveryCode(
            batch: WriteBatch,
            householdId: String,
            uid: String,
            oldCode: String,
        ): Map<String, Any> {
            val newCode = InviteCode.newRecovery()
            if (oldCode.isNotEmpty()) batch.delete(db.inviteDoc(oldCode))
            batch.set(db.inviteDoc(newCode), inviteFields(householdId, uid, expiresAt = null))
            return mapOf(HouseholdFields.RECOVERY_CODE to newCode)
        }

        override suspend fun leave(householdId: String) {
            val uid = auth.ensureSignedIn()
            val batch = db.batch()
            batch.update(db.householdDoc(householdId), removalFields(uid))
            batch.update(db.userDoc(uid), UserFields.HOUSEHOLD_ID, null)
            withServer { batch.commit().await() }
        }
    }

internal fun FirebaseFirestore.userDoc(uid: String) = collection(Collections.USERS).document(uid)

internal fun FirebaseFirestore.householdDoc(id: String) = collection(Collections.HOUSEHOLDS).document(id)

internal fun FirebaseFirestore.inviteDoc(code: String) = collection(Collections.INVITES).document(code)

internal fun removalFields(uid: String): Map<String, Any> =
    mapOf(
        HouseholdFields.MEMBER_IDS to FieldValue.arrayRemove(uid),
        "${HouseholdFields.MEMBERS}.$uid" to FieldValue.delete(),
    )

internal fun inviteFields(householdId: String, uid: String, expiresAt: Timestamp?): Map<String, Any?> =
    mapOf(
        InviteFields.HOUSEHOLD_ID to householdId,
        InviteFields.CREATED_BY to uid,
        InviteFields.CREATED_AT to FieldValue.serverTimestamp(),
        InviteFields.EXPIRES_AT to expiresAt,
    )

/** Document data as the shared schema reads it: Timestamps become epoch millis. Null if it doesn't exist. */
internal fun DocumentSnapshot.plainData(): Map<String, Any?>? =
    data?.mapValues { (_, value) -> if (value is Timestamp) value.toDate().time else value }

internal val SERVER_TIMEOUT = 20.seconds
private const val MAX_LISTEN_RETRIES = 3

internal fun Throwable?.isPermissionDenied(): Boolean =
    (this as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED

/** Runs [block]; timeouts and network failures become [OfflineException], other Firebase errors [ServerException]. */
internal suspend fun <T> withServer(block: suspend () -> T): T =
    try {
        withTimeout(SERVER_TIMEOUT) { block() }
    } catch (e: TimeoutCancellationException) {
        throw OfflineException(e)
    } catch (e: FirebaseException) {
        throw if (e.isNetworkError()) OfflineException(e) else ServerException(e.message ?: "Firebase error", e)
    }

internal fun FirebaseException.isNetworkError(): Boolean =
    this is FirebaseNetworkException ||
        (this is FirebaseFirestoreException && code == FirebaseFirestoreException.Code.UNAVAILABLE)

internal fun DocumentReference.snapshots(): Flow<DocumentSnapshot> =
    callbackFlow {
        val registration =
            addSnapshotListener { snapshot, error ->
                when {
                    error != null -> close(error)
                    snapshot != null -> trySend(snapshot)
                }
            }
        awaitClose { registration.remove() }
    }

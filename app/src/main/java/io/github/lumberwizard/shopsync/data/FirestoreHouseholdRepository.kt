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
import io.github.lumberwizard.shopsync.data.crypto.Keyring
import io.github.lumberwizard.shopsync.data.crypto.LocalProfile
import io.github.lumberwizard.shopsync.domain.crypto.DocCipher
import io.github.lumberwizard.shopsync.domain.crypto.JvmCrypto
import io.github.lumberwizard.shopsync.domain.crypto.KeyChain
import io.github.lumberwizard.shopsync.domain.crypto.LinkKey
import io.github.lumberwizard.shopsync.domain.crypto.MemberKeys
import io.github.lumberwizard.shopsync.domain.household.Household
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
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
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
 * example, that a join records the invite in the user's document in the same batch. Names and the recovery code are
 * sealed with the household key ([HouseholdKeys]); mirrors web/src/lib/household.ts and session.ts.
 */
@Singleton
class FirestoreHouseholdRepository
    @Inject
    constructor(
        private val db: FirebaseFirestore,
        private val auth: AuthRepository,
        private val keyring: Keyring,
        private val keys: HouseholdKeys,
        private val profile: LocalProfile,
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
                        val householdId = HouseholdSchema.user(user.plainData()).householdId
                        when {
                            !user.exists() && user.metadata.isFromCache -> {
                                flowOf(Session.Loading)
                            }

                            householdId == null -> {
                                flowOf(Session.NoHousehold(uid, profile.displayName, removed = wasRemoved))
                            }

                            else -> {
                                householdSession(uid, householdId)
                            }
                        }
                    },
                )
            }

        /** The household, opened again whenever this device gains a key; key sync runs alongside. */
        private fun householdSession(uid: String, householdId: String): Flow<Session> =
            channelFlow {
                val sync = launch { keys.sync(uid, householdId) }
                combine(db.householdDoc(householdId).snapshots(), keyring.keys(householdId)) { doc, held ->
                    toSession(uid, doc, held)
                }.retryWhen { cause, attempt ->
                    attempt < MAX_LISTEN_RETRIES && cause.isPermissionDenied() && db.isStillMember(householdId)
                }.catch { e ->
                    if (!e.isPermissionDenied()) throw e
                    // Another member removed us: forget the household so the next launch starts at onboarding.
                    wasRemoved = true
                    db.userDoc(uid).update(leftHousehold())
                    emit(Session.NoHousehold(uid, profile.displayName, removed = true))
                }.collect { send(it) }
                sync.cancel()
            }

        private fun toSession(uid: String, doc: DocumentSnapshot, held: Map<Int, ByteArray>): Session {
            val data = doc.plainData()
            val household = data?.let { HouseholdSchema.household(doc.id, DocCipher(doc.id, held).openHousehold(it)) }
            return when {
                household != null -> {
                    val mine =
                        household.members
                            .firstOrNull { it.uid == uid }
                            ?.name
                            .orEmpty()
                    val name = mine.ifEmpty { profile.displayName.orEmpty() }
                    Session.InHousehold(uid, name, household.copy(locked = household.keys.keyVersion !in held))
                }

                doc.metadata.isFromCache -> {
                    Session.Loading
                }

                else -> {
                    Session.NoHousehold(uid, profile.displayName)
                }
            }
        }

        override suspend fun create(displayName: String, householdName: String) {
            val uid = auth.ensureSignedIn()
            val householdId = db.collection(Collections.HOUSEHOLDS).document().id
            val device = keyring.device(uid)
            val key = LinkKey(1, JvmCrypto.newKey())
            val cipher = DocCipher(householdId, mapOf(key.version to key.key))
            val recovery = keys.recoveryWrite(householdId, uid, keys.newRecoveryCode(), key)
            val batch = db.batch()
            batch.set(
                db.householdDoc(householdId),
                cipher.sealHousehold(
                    mapOf(
                        HouseholdFields.NAME to householdName,
                        HouseholdFields.MEMBERS to mapOf(uid to displayName),
                    ),
                ) + recovery.fields +
                    mapOf(
                        HouseholdFields.MEMBER_IDS to listOf(uid),
                        HouseholdFields.CREATED_BY to uid,
                        HouseholdFields.CREATED_AT to FieldValue.serverTimestamp(),
                        HouseholdFields.KEY_VERSION to key.version,
                        HouseholdFields.MEMBER_KEYS to mapOf(uid to MemberKeys.publicKeyText(device.public)),
                    ),
            )
            batch.set(db.inviteDoc(recovery.id), recovery.invite)
            batch.set(
                db.userDoc(uid),
                mapOf(UserFields.HOUSEHOLD_ID to householdId, LEGACY_DISPLAY_NAME to FieldValue.delete()),
                SetOptions.merge(),
            )
            // The key goes in first, so the household opens as soon as the listener sees it.
            keyring.add(householdId, mapOf(key.version to key.key))
            profile.displayName = displayName
            withServer { batch.commit().await() }
            wasRemoved = false
        }

        override suspend fun join(displayName: String, request: JoinRequest): JoinResult {
            val code = InviteCode.normalize(request.code) ?: return JoinResult.INVALID_CODE
            val uid = auth.ensureSignedIn()
            val secret = keys.deriveInvite(code)
            val snapshot = withServer { db.inviteDoc(secret.id).get(Source.SERVER).await() }
            val invite = HouseholdSchema.invite(snapshot.plainData())
            // A link carries the key; a typed code unlocks the one its invite holds, if it was shown to be typed.
            val key = request.key ?: invite?.wrappedKey?.let { KeyChain.unwrapInvite(secret, it) }
            return when {
                invite == null -> JoinResult.NOT_FOUND
                invite.isExpired(System.currentTimeMillis()) -> JoinResult.EXPIRED
                key == null -> JoinResult.NEEDS_LINK
                else -> commitJoin(JoinWrite(uid, displayName, invite.householdId, secret.id, key))
            }
        }

        private class JoinWrite(
            val uid: String,
            val displayName: String,
            val householdId: String,
            val inviteId: String,
            val key: LinkKey,
        )

        private suspend fun commitJoin(join: JoinWrite): JoinResult {
            val device = keyring.device(join.uid)
            val cipher = DocCipher(join.householdId, mapOf(join.key.version to join.key.key))
            val batch = db.batch()
            batch.set(
                db.userDoc(join.uid),
                mapOf(
                    UserFields.HOUSEHOLD_ID to join.householdId,
                    UserFields.JOINED_WITH to join.inviteId,
                    LEGACY_DISPLAY_NAME to FieldValue.delete(),
                ),
                SetOptions.merge(),
            )
            batch.update(
                db.householdDoc(join.householdId),
                mapOf(
                    HouseholdFields.MEMBER_IDS to FieldValue.arrayUnion(join.uid),
                    "${HouseholdFields.MEMBER_KEYS}.${join.uid}" to MemberKeys.publicKeyText(device.public),
                ) + cipher.sealHousehold(mapOf("${HouseholdFields.MEMBERS}.${join.uid}" to join.displayName)),
            )
            keyring.add(join.householdId, mapOf(join.key.version to join.key.key))
            profile.displayName = join.displayName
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

        /** A 24-hour invite, shared as a link or QR code carrying the key; nothing on the server unlocks the key. */
        override suspend fun createInvite(householdId: String): Invite {
            val uid = auth.ensureSignedIn()
            val key = keys.currentKey(householdId)
            val code = InviteCode.newInvite()
            val secret = keys.deriveInvite(code)
            val expiresAt = System.currentTimeMillis() + Limits.INVITE_LIFETIME_MILLIS
            val fields = inviteFields(householdId, uid, Timestamp(Date(expiresAt)))
            withServer { db.inviteDoc(secret.id).set(fields).await() }
            return Invite(code, expiresAt, linkKey = key, householdId = householdId, secret = secret)
        }

        override suspend fun makeTypable(invite: Invite): Invite {
            val secret = checkNotNull(invite.secret) { "Not an invite this device created" }
            val key = keys.currentKey(invite.householdId)
            val wrapped = KeyChain.wrapInvite(secret, key.version, key.key)
            withServer { db.inviteDoc(secret.id).update(InviteFields.WRAPPED_KEY, wrapped).await() }
            return invite.copy(typable = true)
        }

        override suspend fun regenerateRecoveryCode(household: Household) {
            val uid = auth.ensureSignedIn()
            val recovery = keys.recoveryWrite(household.id, uid, keys.newRecoveryCode(), keys.currentKey(household.id))
            val batch = db.batch()
            val oldId = household.keys.recoveryId
            if (oldId.isNotEmpty()) batch.delete(db.inviteDoc(oldId))
            batch.set(db.inviteDoc(recovery.id), recovery.invite)
            batch.update(db.householdDoc(household.id), recovery.fields)
            withServer { batch.commit().await() }
        }

        // Removing someone rotates the key, which also replaces the recovery code they saw.
        override suspend fun removeMember(householdId: String, uid: String) {
            if (!keys.rotate(householdId, removing = uid)) throw ServerException("Household key not rotated")
        }

        // This device has the key and shouldn't make the next one: a remaining member's device rotates it.
        override suspend fun leave(householdId: String) {
            val uid = auth.ensureSignedIn()
            val batch = db.batch()
            batch.update(db.householdDoc(householdId), removalFields(uid) + (HouseholdFields.ROTATION_NEEDED to true))
            batch.update(db.userDoc(uid), leftHousehold())
            withServer { batch.commit().await() }
        }
    }

/**
 * A refused listener doesn't always mean removal: the listener starts as soon as this device's own create or join is
 * written locally, and can reach the server before that write does. So let pending writes land, then ask the server
 * directly. Offline counts as still a member; the listener retries.
 */
internal suspend fun FirebaseFirestore.isStillMember(householdId: String): Boolean =
    try {
        withServer {
            waitForPendingWrites().await()
            householdDoc(householdId).get(Source.SERVER).await()
        }
        true
    } catch (e: ServerException) {
        !e.cause.isPermissionDenied()
    }

/** The user doc update for no longer being in a household; a name from before encryption goes too. */
internal fun leftHousehold(): Map<String, Any?> =
    mapOf(UserFields.HOUSEHOLD_ID to null, LEGACY_DISPLAY_NAME to FieldValue.delete())

/** Users' documents from before encryption held their name; it goes whenever the document is written. */
internal const val LEGACY_DISPLAY_NAME = "displayName"

internal fun FirebaseFirestore.userDoc(uid: String) = collection(Collections.USERS).document(uid)

internal fun FirebaseFirestore.householdDoc(id: String) = collection(Collections.HOUSEHOLDS).document(id)

internal fun FirebaseFirestore.inviteDoc(id: String) = collection(Collections.INVITES).document(id)

internal fun inviteFields(
    householdId: String,
    uid: String,
    expiresAt: Timestamp?,
    wrappedKey: String? = null,
): Map<String, Any?> =
    mapOf(
        InviteFields.HOUSEHOLD_ID to householdId,
        InviteFields.CREATED_BY to uid,
        InviteFields.CREATED_AT to FieldValue.serverTimestamp(),
        InviteFields.EXPIRES_AT to expiresAt,
    ) + wrappedKey?.let { mapOf(InviteFields.WRAPPED_KEY to it) }.orEmpty()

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

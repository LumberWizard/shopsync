package io.github.lumberwizard.shopsync.data

import android.util.Log
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Transaction
import io.github.lumberwizard.shopsync.data.crypto.Keyring
import io.github.lumberwizard.shopsync.domain.crypto.DocCipher
import io.github.lumberwizard.shopsync.domain.crypto.InviteSecret
import io.github.lumberwizard.shopsync.domain.crypto.JvmCrypto
import io.github.lumberwizard.shopsync.domain.crypto.KeyChain
import io.github.lumberwizard.shopsync.domain.crypto.LinkKey
import io.github.lumberwizard.shopsync.domain.crypto.MemberKeyWrap
import io.github.lumberwizard.shopsync.domain.crypto.MemberKeys
import io.github.lumberwizard.shopsync.domain.household.HouseholdKeyState
import io.github.lumberwizard.shopsync.domain.household.InviteCode
import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.HouseholdFields
import io.github.lumberwizard.shopsync.domain.schema.HouseholdSchema
import io.github.lumberwizard.shopsync.domain.schema.KeyFields
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A recovery code and its derived secret. PBKDF2 is slow, so this is made before any transaction starts. */
class RecoveryCode(
    val code: String,
    val secret: InviteSecret,
)

/** What a new recovery code writes: its invite (holding the key) and the household fields that point at it. */
class RecoveryWrite(
    val id: String,
    val invite: Map<String, Any?>,
    val fields: Map<String, Any?>,
)

/**
 * The household key's life on the server: recovery codes that unlock it, rotation, and [sync], which keeps this
 * device's keys complete. Mirrors web/src/lib/household.ts and keySync.ts; see docs/PLAN.md → "Privacy and
 * encryption".
 */
@Singleton
class HouseholdKeys
    @Inject
    constructor(
        private val db: FirebaseFirestore,
        private val auth: AuthRepository,
        private val keyring: Keyring,
        private val dispatchers: AppDispatchers,
    ) {
        /** The newest household key this device holds; a [ServerException] if none, as it can't write without one. */
        suspend fun currentKey(householdId: String): LinkKey {
            val keys = keyring.householdKeys(householdId)
            val version = keys.keys.maxOrNull() ?: throw ServerException("No household key on this device yet")
            return LinkKey(version, keys.getValue(version))
        }

        suspend fun newRecoveryCode(): RecoveryCode =
            withContext(dispatchers.default) {
                val code = InviteCode.newRecovery()
                RecoveryCode(code, JvmCrypto.deriveInvite(code))
            }

        suspend fun deriveInvite(code: String): InviteSecret =
            withContext(dispatchers.default) { JvmCrypto.deriveInvite(code) }

        fun recoveryWrite(householdId: String, uid: String, recovery: RecoveryCode, key: LinkKey): RecoveryWrite {
            val cipher = DocCipher(householdId, mapOf(key.version to key.key))
            val wrapped = KeyChain.wrapInvite(recovery.secret, key.version, key.key)
            return RecoveryWrite(
                id = recovery.secret.id,
                invite = inviteFields(householdId, uid, expiresAt = null, wrappedKey = wrapped),
                fields =
                    mapOf(HouseholdFields.RECOVERY_ID to recovery.secret.id) +
                        cipher.sealHousehold(mapOf(HouseholdFields.RECOVERY_CODE to recovery.code)),
            )
        }

        /**
         * Rotates the household key: the next version, the old key chained to it, a new recovery code (the old one
         * unlocks only the old key) and the new key delivered to each remaining member's device. One transaction on
         * the household, so only one device rotates a given version. [removing] is a member to remove in the same
         * write. False if nothing was rotated: another device got there first, or this one lacks the current key.
         */
        suspend fun rotate(householdId: String, removing: String? = null): Boolean {
            val uid = auth.ensureSignedIn()
            val held = keyring.householdKeys(householdId)
            val recovery = newRecoveryCode()
            val rotated =
                withServer {
                    db
                        .runTransaction { tx -> rotation(tx, Rotation(householdId, uid, held, recovery, removing)) }
                        .await()
                }
            rotated?.let { keyring.add(householdId, mapOf(it.version to it.key)) }
            return rotated != null
        }

        private class Rotation(
            val householdId: String,
            val uid: String,
            val held: Map<Int, ByteArray>,
            val recovery: RecoveryCode,
            val removing: String?,
        )

        /** Runs on the transaction's thread, so it can't suspend; the slow PBKDF2 was done beforehand. */
        private fun rotation(tx: Transaction, rotation: Rotation): LinkKey? {
            val householdId = rotation.householdId
            val state = tx.get(db.householdDoc(householdId)).keyState()
            val version = state?.keyVersion ?: 0
            val current = rotation.held[version]
            // Without the flag another device rotated first; the transaction may also be retrying after that.
            val due = rotation.removing != null || state?.rotationNeeded == true
            if (state == null || current == null || !due) return null
            val next = LinkKey(version + 1, JvmCrypto.newKey())
            val recovery = recoveryWrite(householdId, rotation.uid, rotation.recovery, next)
            if (state.recoveryId.isNotEmpty()) tx.delete(db.inviteDoc(state.recoveryId))
            tx.set(db.inviteDoc(recovery.id), recovery.invite)
            for ((member, publicKey) in state.memberKeys.filterKeys { it != rotation.removing }) {
                val wrap = wrapFor(householdId, member, publicKey, next) ?: continue
                tx.set(db.memberKeyDoc(householdId, member), wrap.toFields())
            }
            val chain = KeyChain.chainEntry(householdId, version, current, next.key)
            val fields =
                mapOf(
                    HouseholdFields.KEY_VERSION to next.version,
                    "${HouseholdFields.KEY_CHAIN}.$version" to chain,
                    HouseholdFields.ROTATION_NEEDED to false,
                ) + recovery.fields + rotation.removing?.let(::removalFields).orEmpty()
            tx.update(db.householdDoc(householdId), fields)
            return next
        }

        /**
         * Keeps this device's keys for the household complete until cancelled:
         * - older versions, opened from the household's key chain;
         * - a newer version delivered to this device (`keys/{me}`) after a rotation;
         * - a rotation, when a member has left and asked for one;
         * - the current key delivered to members whose devices lack it (they joined with a link from before a
         *   rotation).
         */
        suspend fun sync(uid: String, householdId: String) {
            combine(
                db.householdDoc(householdId).snapshots().map { it.keyState() },
                db.memberKeysCollection(householdId).snapshots().map { snapshot ->
                    snapshot.documents.associate { it.id to it.toWrap() }
                },
                keyring.keys(householdId),
            ) { state, delivered, _ -> state to delivered }
                .conflate()
                .retryWhen { cause, attempt ->
                    // Listeners can start before the server has this device's own create or join.
                    val retry = attempt < MAX_LISTEN_RETRIES && cause.isPermissionDenied()
                    if (retry) db.waitForPendingWrites().await()
                    retry
                }.catch { e ->
                    // Removal is noticed by the session; anything else just stops syncing until the next session.
                    if (!e.isPermissionDenied()) Log.w(TAG, "Key sync stopped", e)
                }.collect { (state, delivered) ->
                    if (state != null) reconcile(uid, householdId, state, delivered)
                }
        }

        private suspend fun reconcile(
            uid: String,
            householdId: String,
            state: HouseholdKeyState,
            delivered: Map<String, MemberKeyWrap>,
        ) {
            val mine = delivered[uid]
            if (mine != null && mine.keyVersion !in keyring.householdKeys(householdId)) {
                val device = keyring.device(uid)
                MemberKeys
                    .unwrapForMember(householdId, uid, device.private, mine)
                    ?.let { keyring.add(householdId, mapOf(mine.keyVersion to it)) }
            }
            val held = KeyChain.extend(householdId, keyring.householdKeys(householdId), state.keyChain)
            keyring.add(householdId, held)
            val current = held[state.keyVersion] ?: return
            if (state.rotationNeeded) {
                try {
                    rotate(householdId)
                } catch (e: ServerException) {
                    Log.w(TAG, "Key rotation failed", e)
                }
            } else {
                deliver(uid, householdId, state, delivered, LinkKey(state.keyVersion, current))
            }
        }

        private fun deliver(
            uid: String,
            householdId: String,
            state: HouseholdKeyState,
            delivered: Map<String, MemberKeyWrap>,
            current: LinkKey,
        ) {
            val lacking =
                state.memberKeys.filterKeys {
                    it != uid && (delivered[it]?.keyVersion ?: 0) < current.version
                }
            for ((member, publicKey) in lacking) {
                val wrap = wrapFor(householdId, member, publicKey, current) ?: continue
                db
                    .memberKeyDoc(householdId, member)
                    .set(wrap.toFields())
                    .addOnFailureListener { Log.w(TAG, "Key delivery refused", it) }
            }
        }

        private fun wrapFor(householdId: String, uid: String, publicKey: String, key: LinkKey): MemberKeyWrap? =
            MemberKeys
                .publicKey(
                    publicKey,
                )?.let { MemberKeys.wrapForMember(householdId, uid, it, key.version, key.key) }

        private companion object {
            const val TAG = "ShopSyncKeys"
            const val MAX_LISTEN_RETRIES = 3L
        }
    }

internal fun FirebaseFirestore.memberKeysCollection(householdId: String) =
    householdDoc(householdId).collection(HouseholdCollections.KEYS)

internal fun FirebaseFirestore.memberKeyDoc(householdId: String, uid: String) =
    memberKeysCollection(householdId).document(uid)

/** The household's key fields, or null if the document doesn't exist. */
internal fun DocumentSnapshot.keyState(): HouseholdKeyState? = plainData()?.let(HouseholdSchema::keyState)

internal fun DocumentSnapshot.toWrap(): MemberKeyWrap =
    MemberKeyWrap(
        keyVersion = (get(KeyFields.KEY_VERSION) as? Number)?.toInt() ?: 0,
        ephemeralKey = getString(KeyFields.EPHEMERAL_KEY).orEmpty(),
        sealedKey = getString(KeyFields.KEY).orEmpty(),
    )

internal fun MemberKeyWrap.toFields(): Map<String, Any> =
    mapOf(
        KeyFields.KEY_VERSION to keyVersion,
        KeyFields.EPHEMERAL_KEY to ephemeralKey,
        KeyFields.KEY to sealedKey,
    )

/** The member-entry fields removed with a member (their key goes too, so rotations skip them). */
internal fun removalFields(uid: String): Map<String, Any> =
    mapOf(
        HouseholdFields.MEMBER_IDS to FieldValue.arrayRemove(uid),
        "${HouseholdFields.MEMBERS}.$uid" to FieldValue.delete(),
        "${HouseholdFields.MEMBER_KEYS}.$uid" to FieldValue.delete(),
    )

package io.github.lumberwizard.shopsync.data

import android.util.Log
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import io.github.lumberwizard.shopsync.data.crypto.Keyring
import io.github.lumberwizard.shopsync.domain.crypto.DocCipher
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.FieldOp
import io.github.lumberwizard.shopsync.domain.schema.Fields
import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ListSchema
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores and items under `households/{id}`. Shapes come from the shared schema, which firestore.rules checks; text
 * fields are sealed on the way out and opened on the way in with the household keys this device holds.
 */
@Singleton
class FirestoreListRepository
    @Inject
    constructor(
        private val db: FirebaseFirestore,
        private val keyring: Keyring,
    ) : ListRepository {
        private val unreadableCounts = MutableStateFlow<Map<String, Int>>(emptyMap())

        // Writes are sealed off the caller's thread, one batch at a time, so they reach Firestore in order.
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val writing = Mutex()

        override fun stores(householdId: String): Flow<List<Store>> =
            opened(householdId, HouseholdCollections.STORES).map { docs ->
                docs.map { (id, data) -> ListSchema.store(id, data) }
            }

        override fun items(householdId: String): Flow<List<Item>> =
            opened(householdId, HouseholdCollections.ITEMS).map { docs ->
                docs.map { (id, data) -> ListSchema.item(id, data) }
            }

        override fun unreadable(householdId: String): Flow<Int> =
            unreadableCounts.map { counts -> counts.filterKeys { it.startsWith("$householdId/") }.values.sum() }

        /** The readable documents of a collection, opened again whenever this device gains a key. */
        private fun opened(householdId: String, name: String): Flow<List<Pair<String, Map<String, Any?>>>> =
            combine(listen(householdId, name), keyring.keys(householdId)) { snapshot, keys ->
                val cipher = DocCipher(householdId, keys)
                val docs =
                    snapshot.documents.mapNotNull { doc ->
                        cipher.openFields(name, doc.id, doc.plainData().orEmpty())?.let { doc.id to it }
                    }
                unreadableCounts.update { it + ("$householdId/$name" to snapshot.size() - docs.size) }
                docs
            }

        /**
         * A refused listener doesn't always mean removal: lists start as soon as this device's own create or join is
         * written locally, which can be before the server has it. So let pending writes land and listen again; after
         * a few refusals the session has noticed the removal.
         */
        private fun listen(householdId: String, name: String): Flow<QuerySnapshot> =
            collection(householdId, name).snapshots().retryWhen { cause, attempt ->
                val retry = attempt < MAX_LISTEN_RETRIES && cause.isPermissionDenied()
                if (retry) db.waitForPendingWrites().await()
                retry
            }

        override fun write(householdId: String, writes: List<DocWrite>) {
            if (writes.isEmpty()) return
            scope.launch {
                writing.withLock {
                    val cipher = DocCipher(householdId, keyring.householdKeys(householdId))
                    if (!cipher.canSeal()) {
                        Log.w(TAG, "No household key on this device; write dropped")
                        return@withLock
                    }
                    val batch = db.batch()
                    for (write in writes) {
                        val target = collection(householdId, write.collection)
                        when (write) {
                            is DocWrite.Create -> {
                                // The id comes first: sealed text is bound to its document.
                                val doc = target.document()
                                batch.set(doc, cipher.sealFields(write.collection, doc.id, write.fields).toFirestore())
                            }

                            is DocWrite.Update -> {
                                val sealed = cipher.sealFields(write.collection, write.id, write.fields)
                                batch.update(target.document(write.id), sealed.toFirestore())
                            }

                            is DocWrite.Delete -> {
                                batch.delete(target.document(write.id))
                            }
                        }
                    }
                    // Rejections only happen for writes the rules refuse, which the shared schema shouldn't produce.
                    batch.commit().addOnFailureListener { Log.w(TAG, "List write refused", it) }
                }
            }
        }

        private fun collection(householdId: String, name: String): CollectionReference =
            db.householdDoc(householdId).collection(name)

        private companion object {
            const val TAG = "ShopSyncLists"
            const val MAX_LISTEN_RETRIES = 3L
        }
    }

/** Shared field operations become the Firestore SDK's sentinels. */
internal fun Fields.toFirestore(): Map<String, Any?> =
    mapValues { (_, value) ->
        when (value) {
            is FieldOp.Increment -> FieldValue.increment(value.by)
            FieldOp.Delete -> FieldValue.delete()
            else -> value
        }
    }

internal fun Query.snapshots(): Flow<QuerySnapshot> =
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

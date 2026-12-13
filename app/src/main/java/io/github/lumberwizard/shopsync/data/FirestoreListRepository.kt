package io.github.lumberwizard.shopsync.data

import android.util.Log
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.FieldOp
import io.github.lumberwizard.shopsync.domain.schema.Fields
import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ListSchema
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Stores and items under `households/{id}`. Shapes come from the shared schema, which firestore.rules checks. */
@Singleton
class FirestoreListRepository
    @Inject
    constructor(
        private val db: FirebaseFirestore,
    ) : ListRepository {
        override fun stores(householdId: String): Flow<List<Store>> =
            collection(householdId, HouseholdCollections.STORES).snapshots().map { snapshot ->
                snapshot.documents.map { ListSchema.store(it.id, it.plainData().orEmpty()) }
            }

        override fun items(householdId: String): Flow<List<Item>> =
            collection(householdId, HouseholdCollections.ITEMS).snapshots().map { snapshot ->
                snapshot.documents.map { ListSchema.item(it.id, it.plainData().orEmpty()) }
            }

        override fun write(householdId: String, writes: List<DocWrite>) {
            if (writes.isEmpty()) return
            val batch = db.batch()
            for (write in writes) {
                val target = collection(householdId, write.collection)
                when (write) {
                    is DocWrite.Create -> batch.set(target.document(), write.fields.toFirestore())
                    is DocWrite.Update -> batch.update(target.document(write.id), write.fields.toFirestore())
                    is DocWrite.Delete -> batch.delete(target.document(write.id))
                }
            }
            // Rejections only happen for writes the rules refuse, which the shared schema shouldn't produce.
            batch.commit().addOnFailureListener { Log.w(TAG, "List write refused", it) }
        }

        private fun collection(householdId: String, name: String): CollectionReference =
            db.householdDoc(householdId).collection(name)

        private companion object {
            const val TAG = "ShopSyncLists"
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

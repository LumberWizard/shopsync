package io.github.lumberwizard.shopsync.testing

import io.github.lumberwizard.shopsync.data.DocWrite
import io.github.lumberwizard.shopsync.data.ListRepository
import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.FieldOp
import io.github.lumberwizard.shopsync.domain.schema.Fields
import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ListSchema
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Keeps documents in memory and applies writes the way Firestore would, field operations included. */
class FakeListRepository : ListRepository {
    private val docs = MutableStateFlow<Map<String, Map<String, Fields>>>(emptyMap())
    private var nextId = 0

    /** Every batch written, in order. */
    val batches = mutableListOf<List<DocWrite>>()

    override fun stores(householdId: String): Flow<List<Store>> =
        docs.map { all -> all[HouseholdCollections.STORES].orEmpty().map { (id, data) -> ListSchema.store(id, data) } }

    override fun items(householdId: String): Flow<List<Item>> =
        docs.map { all -> all[HouseholdCollections.ITEMS].orEmpty().map { (id, data) -> ListSchema.item(id, data) } }

    override fun write(householdId: String, writes: List<DocWrite>) {
        batches += writes
        writes.forEach(::apply)
    }

    /** Adds a document directly, as another member's device would. Returns its id. */
    fun put(collection: String, fields: Fields, id: String = "${collection}${nextId++}"): String {
        docs.value = docs.value.plus(collection to docs.value[collection].orEmpty().plus(id to fields))
        return id
    }

    fun doc(collection: String, id: String): Fields? = docs.value[collection]?.get(id)

    fun ids(collection: String): Set<String> = docs.value[collection].orEmpty().keys

    private fun apply(write: DocWrite) {
        val current = docs.value[write.collection].orEmpty()
        val updated =
            when (write) {
                is DocWrite.Create -> current + ("${write.collection}${nextId++}" to write.fields)
                is DocWrite.Update -> current + (write.id to merge(checkNotNull(current[write.id]), write.fields))
                is DocWrite.Delete -> current - write.id
            }
        docs.value = docs.value + (write.collection to updated)
    }

    private fun merge(data: Fields, update: Fields): Fields {
        val result = data.toMutableMap()
        for ((key, value) in update) {
            when (value) {
                FieldOp.Delete -> result.remove(key)
                is FieldOp.Increment -> result[key] = ((result[key] as? Number)?.toLong() ?: 0L) + value.by
                else -> result[key] = value
            }
        }
        return result
    }
}

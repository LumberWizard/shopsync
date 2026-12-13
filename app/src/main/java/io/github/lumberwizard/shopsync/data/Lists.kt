package io.github.lumberwizard.shopsync.data

import io.github.lumberwizard.shopsync.domain.model.Item
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.Fields
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

/** Who is looking at the lists: the household they belong to and their own uid (recorded on what they add). */
data class ListScope(
    val householdId: String,
    val uid: String,
)

/** One document write under a household, with fields built by the shared StoreWrites and ItemWrites. */
sealed interface DocWrite {
    val collection: String

    /** A new document with a generated id. */
    data class Create(
        override val collection: String,
        val fields: Fields,
    ) : DocWrite

    data class Update(
        override val collection: String,
        val id: String,
        val fields: Fields,
    ) : DocWrite

    data class Delete(
        override val collection: String,
        val id: String,
    ) : DocWrite
}

/**
 * A household's stores and items as last seen; [loaded] is false until the first snapshot of both. [unreadable]
 * counts documents this device can't open yet (sealed with a key version it hasn't received).
 */
data class ListData(
    val stores: List<Store> = emptyList(),
    val items: List<Item> = emptyList(),
    val loaded: Boolean = false,
    val unreadable: Int = 0,
)

interface ListRepository {
    fun stores(householdId: String): Flow<List<Store>>

    fun items(householdId: String): Flow<List<Item>>

    /** How many of the household's stores and items this device can't open yet. */
    fun unreadable(householdId: String): Flow<Int> = flowOf(0)

    /**
     * Applies [writes] as one batch. Doesn't wait for the server: Firestore applies the batch locally at once and
     * sends it when it can, so lists work offline.
     */
    fun write(householdId: String, writes: List<DocWrite>)
}

/** Stores and items together. A failed listener (for example after being removed) ends with what was seen. */
fun ListRepository.data(householdId: String): Flow<ListData> =
    combine(stores(householdId), items(householdId), unreadable(householdId)) { stores, items, unreadable ->
        ListData(stores, items, loaded = true, unreadable = unreadable)
    }.catch { emit(ListData(loaded = true)) }

/** Where background work runs; injected rather than hard-coded, so tests can replace it. */
class AppDispatchers(
    val default: CoroutineDispatcher = Dispatchers.Default,
    val io: CoroutineDispatcher = Dispatchers.IO,
)

/** The current time, injectable so tests can fix it. */
fun interface Clock {
    fun nowMillis(): Long
}

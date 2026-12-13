package io.github.lumberwizard.shopsync.testing

import io.github.lumberwizard.shopsync.data.Clock
import io.github.lumberwizard.shopsync.data.ListScope
import io.github.lumberwizard.shopsync.domain.model.Store
import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.ItemDraft
import io.github.lumberwizard.shopsync.domain.schema.ItemFields
import io.github.lumberwizard.shopsync.domain.schema.ItemWrites
import io.github.lumberwizard.shopsync.domain.schema.StoreDraft
import io.github.lumberwizard.shopsync.domain.schema.StoreWrites

val testScope = ListScope("h1", "me")

const val NOW = 1_000_000L

val testClock = Clock { NOW }

fun FakeListRepository.addStore(
    name: String,
    sortOrder: Int = 0,
    kind: Store.Kind = Store.Kind.CATEGORY,
    includes: Set<String> = emptySet(),
): String = put(HouseholdCollections.STORES, StoreWrites.newStore(StoreDraft(name, kind, includes), sortOrder, 1))

/** A catalog item bought at [storeIds]; on the list unless [onList] is false. */
fun FakeListRepository.addItem(name: String, storeIds: Set<String>, onList: Boolean = true): String {
    val fields = ItemWrites.newItem(ItemDraft(name, storeIds), "someone", 1)
    return put(HouseholdCollections.ITEMS, if (onList) fields else fields - ItemFields.NEED)
}

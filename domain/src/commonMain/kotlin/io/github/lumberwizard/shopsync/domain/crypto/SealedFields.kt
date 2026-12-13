package io.github.lumberwizard.shopsync.domain.crypto

import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import io.github.lumberwizard.shopsync.domain.schema.HouseholdFields
import io.github.lumberwizard.shopsync.domain.schema.ItemFields
import io.github.lumberwizard.shopsync.domain.schema.StoreFields

/**
 * Which fields hold household text and are stored sealed. Everything else (ids, counts, times, list state) stays
 * plaintext, so the rules can check shapes, counts can use server increments and concurrent edits merge per field.
 */
object SealedFields {
    val HOUSEHOLD: Set<String> = setOf(HouseholdFields.NAME, HouseholdFields.RECOVERY_CODE)

    /** Maps in the household document whose every value is sealed (as `members.<uid>`). */
    val HOUSEHOLD_MAPS: Set<String> = setOf(HouseholdFields.MEMBERS)

    val STORE: Set<String> = setOf(StoreFields.NAME)
    val ITEM: Set<String> = setOf(ItemFields.NAME, ItemFields.NOTE, ItemFields.UNIT)

    /** The sealed fields of a document in a household subcollection. */
    fun of(collection: String): Set<String> =
        when (collection) {
            HouseholdCollections.STORES -> STORE
            HouseholdCollections.ITEMS -> ITEM
            else -> emptySet()
        }
}

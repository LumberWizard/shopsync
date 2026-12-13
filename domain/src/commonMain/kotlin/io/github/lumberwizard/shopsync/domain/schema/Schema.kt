@file:OptIn(ExperimentalJsExport::class)

package io.github.lumberwizard.shopsync.domain.schema

import kotlin.js.ExperimentalJsExport
import kotlin.js.JsExport

/*
 * Firestore collection and field names, shared by the Android and web apps. They must match firestore.rules, which
 * checks every write against them.
 */

@JsExport
object Collections {
    const val USERS: String = "users"
    const val HOUSEHOLDS: String = "households"
    const val INVITES: String = "invites"
}

@JsExport
object UserFields {
    const val DISPLAY_NAME: String = "displayName"
    const val HOUSEHOLD_ID: String = "householdId"

    /** The invite code used to join; the rules read it to check a join. */
    const val JOINED_WITH: String = "joinedWith"
}

@JsExport
object HouseholdFields {
    const val NAME: String = "name"
    const val MEMBER_IDS: String = "memberIds"

    /** uid → display name, kept in step with [MEMBER_IDS]. */
    const val MEMBERS: String = "members"
    const val CREATED_BY: String = "createdBy"
    const val CREATED_AT: String = "createdAt"
    const val RECOVERY_CODE: String = "recoveryCode"
}

@JsExport
object InviteFields {
    const val HOUSEHOLD_ID: String = "householdId"
    const val CREATED_BY: String = "createdBy"
    const val CREATED_AT: String = "createdAt"

    /** A timestamp, or null for the household's recovery code, which never expires. */
    const val EXPIRES_AT: String = "expiresAt"
}

/** Limits the rules enforce; the apps apply them while typing. */
@JsExport
object Limits {
    const val PERSON_NAME: Int = 40
    const val HOUSEHOLD_NAME: Int = 60

    /** Invites last 24 hours; the rules allow up to 25 to absorb clock differences. */
    const val INVITE_LIFETIME_MILLIS: Int = 24 * 60 * 60 * 1000
}

/** Subcollections of `households/{hid}`. */
@JsExport
object HouseholdCollections {
    const val STORES: String = "stores"
    const val ITEMS: String = "items"
}

/** `households/{hid}/stores/{sid}`: a store or a category. Times are epoch milliseconds. */
@JsExport
object StoreFields {
    const val NAME: String = "name"

    /** `CATEGORY` or `STORE`. */
    const val KIND: String = "kind"

    /** For a store: the ids of the categories it also covers. */
    const val INCLUDES: String = "includes"
    const val SORT_ORDER: String = "sortOrder"
    const val ARCHIVED: String = "archived"

    /** Item id → position along the store, 0 to 1 (learned from carts, milestone 4). */
    const val WALK_ORDER: String = "walkOrder"
    const val LAST_USED_AT: String = "lastUsedAt"

    /** Which starter category this came from, so the starter set isn't added twice. */
    const val STARTER: String = "starter"
    const val CREATED_AT: String = "createdAt"
}

/** `households/{hid}/items/{iid}`: one catalog item, on the list while it has a need. Times are epoch millis. */
@JsExport
object ItemFields {
    const val NAME: String = "name"

    /** The normalized name (see NameKey), for matching. */
    const val NAME_KEY: String = "nameKey"
    const val UNIT: String = "unit"
    const val DEFAULT_QTY: String = "defaultQty"
    const val NOTE: String = "note"
    const val BARCODES: String = "barcodes"

    /** A list of `{storeId, stockThreshold?}`. */
    const val STORE_RULES: String = "storeRules"
    const val STOCK: String = "stock"

    /** `{qty?, onlyStores?, addedBy, addedAt}` while on the list; absent otherwise. */
    const val NEED: String = "need"
    const val IN_CART: String = "inCart"
    const val UNAVAILABLE_AT: String = "unavailableAt"
    const val PURCHASE_COUNT: String = "purchaseCount"
    const val LAST_BOUGHT_AT: String = "lastBoughtAt"
    const val LAST_BOUGHT_STORE: String = "lastBoughtStore"
    const val CREATED_AT: String = "createdAt"
}

/** Fields inside an item's `need` map and its `storeRules` entries. */
@JsExport
object NeedFields {
    const val QTY: String = "qty"
    const val ONLY_STORES: String = "onlyStores"
    const val ADDED_BY: String = "addedBy"
    const val ADDED_AT: String = "addedAt"
    const val STORE_ID: String = "storeId"
    const val STOCK_THRESHOLD: String = "stockThreshold"
}

/** Lengths the rules enforce for lists. */
@JsExport
object ListLimits {
    const val STORE_NAME: Int = 40
    const val ITEM_NAME: Int = 80
    const val NOTE: Int = 200
    const val UNIT: Int = 20
}

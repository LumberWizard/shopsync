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

/** `users/{uid}`. The member's name isn't here: it's sealed in the household's `members`. */
@JsExport
object UserFields {
    const val HOUSEHOLD_ID: String = "householdId"

    /** The id of the invite used to join; the rules read it to check a join. */
    const val JOINED_WITH: String = "joinedWith"
}

@JsExport
object HouseholdFields {
    const val NAME: String = "name"
    const val MEMBER_IDS: String = "memberIds"

    /** uid → sealed display name, kept in step with [MEMBER_IDS]. */
    const val MEMBERS: String = "members"
    const val CREATED_BY: String = "createdBy"
    const val CREATED_AT: String = "createdAt"

    /** The recovery code, sealed, so members can show it. */
    const val RECOVERY_CODE: String = "recoveryCode"

    /** The recovery invite's id (see KeyParams); the rules check the non-expiring invite against it. */
    const val RECOVERY_ID: String = "recoveryId"

    /** The current household key's version, from 1; it goes up by one at each rotation. */
    const val KEY_VERSION: String = "keyVersion"

    /** Version → that version's key sealed under the next one, so the current key opens every older value. */
    const val KEY_CHAIN: String = "keyChain"

    /** uid → the member device's ECDH P-256 public key (base64url SPKI), for delivering new household keys. */
    const val MEMBER_KEYS: String = "memberKeys"

    /** Set when a member leaves; the next remaining device to see it rotates the household key. */
    const val ROTATION_NEEDED: String = "rotationNeeded"
}

/** `households/{hid}/keys/{uid}`: the current household key, delivered to one member's device key. */
@JsExport
object KeyFields {
    const val KEY_VERSION: String = "keyVersion"

    /** The sender's ephemeral ECDH public key (base64url SPKI). */
    const val EPHEMERAL_KEY: String = "epk"

    /** The household key, sealed under the HKDF of the ECDH secret. */
    const val KEY: String = "key"
}

@JsExport
object InviteFields {
    const val HOUSEHOLD_ID: String = "householdId"
    const val CREATED_BY: String = "createdBy"
    const val CREATED_AT: String = "createdAt"

    /** A timestamp, or null for the household's recovery code, which never expires. */
    const val EXPIRES_AT: String = "expiresAt"

    /**
     * The household key sealed under the code's derived key, for joining by a typed code. Links carry the key
     * instead, so an invite shown only as a QR code or link has none.
     */
    const val WRAPPED_KEY: String = "wrappedKey"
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
    const val KEYS: String = "keys"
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

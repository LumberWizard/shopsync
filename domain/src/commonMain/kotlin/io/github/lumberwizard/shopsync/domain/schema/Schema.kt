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

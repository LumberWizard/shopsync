@file:OptIn(ExperimentalJsExport::class)

package io.github.lumberwizard.shopsync.domain.web

import io.github.lumberwizard.shopsync.domain.NameKey
import io.github.lumberwizard.shopsync.domain.household.Household
import io.github.lumberwizard.shopsync.domain.household.InviteCode
import io.github.lumberwizard.shopsync.domain.household.JoinLink
import io.github.lumberwizard.shopsync.domain.schema.HouseholdSchema

/*
 * The domain as the web app sees it: plain functions and classes with JavaScript-friendly types (arrays, numbers),
 * taking Firestore document data as the web SDK returns it.
 */

@JsExport
class WebMember(
    val uid: String,
    val name: String,
)

@JsExport
class WebHousehold(
    val id: String,
    val name: String,
    val members: Array<WebMember>,
    val recoveryCode: String,
)

@JsExport
class WebUser(
    val displayName: String?,
    val householdId: String?,
)

@JsExport
class WebInvite(
    val householdId: String,
    /** Epoch milliseconds, or null for a recovery code. */
    val expiresAtMillis: Double?,
    val expired: Boolean,
)

@JsExport
fun parseUser(data: Any?): WebUser {
    val user = HouseholdSchema.user(documentMap(data))
    return WebUser(user.displayName, user.householdId)
}

/** Null when the document doesn't exist ([data] undefined). */
@JsExport
fun parseHousehold(id: String, data: Any?): WebHousehold? = HouseholdSchema.household(id, documentMap(data))?.toWeb()

@JsExport
fun parseInvite(data: Any?, nowMillis: Double): WebInvite? {
    val invite = HouseholdSchema.invite(documentMap(data)) ?: return null
    return WebInvite(invite.householdId, invite.expiresAtMillis?.toDouble(), invite.isExpired(nowMillis.toLong()))
}

/** Invite and recovery codes, and the join links that carry them. */
@JsExport
object Invites {
    fun newInvite(): String = InviteCode.newInvite()

    fun newRecovery(): String = InviteCode.newRecovery()

    /** The canonical code for typed input, or null if it can't be one. */
    fun normalize(input: String): String? = InviteCode.normalize(input)

    /** Display form: groups of four joined by dashes. */
    fun format(code: String): String = InviteCode.format(code)

    fun buildLink(code: String, host: String): String = JoinLink.build(code, host)

    /** The invite code in a link, a pasted message or typed text; null if there is none. */
    fun parseLink(text: String): String? = JoinLink.parse(text)
}

@JsExport
fun nameKey(name: String): String = NameKey.of(name)

private fun Household.toWeb() =
    WebHousehold(id, name, members.map { WebMember(it.uid, it.name) }.toTypedArray(), recoveryCode)

/** Firestore web document data → a map the shared schema reads: Timestamps become epoch millis. */
internal fun documentMap(data: Any?): Map<String, Any?>? {
    if (data == null || jsTypeOf(data) == "undefined") return null
    @Suppress("UNCHECKED_CAST")
    return convert(data) as? Map<String, Any?>
}

private fun convert(value: Any?): Any? {
    val dynamicValue = value.asDynamic()
    return when {
        value == null || jsTypeOf(value) != "object" -> {
            value
        }

        jsTypeOf(dynamicValue.toMillis) == "function" -> {
            (dynamicValue.toMillis() as Double).toLong()
        }

        js("Array").isArray(value) as Boolean -> {
            (value.unsafeCast<Array<Any?>>()).map(::convert)
        }

        else -> {
            val keys = js("Object").keys(value).unsafeCast<Array<String>>()
            keys.associateWith { convert(dynamicValue[it]) }
        }
    }
}

@file:OptIn(ExperimentalJsExport::class)

package io.github.lumberwizard.shopsync.domain.web

import io.github.lumberwizard.shopsync.domain.crypto.Aad
import io.github.lumberwizard.shopsync.domain.crypto.Base64Url
import io.github.lumberwizard.shopsync.domain.crypto.Envelope
import io.github.lumberwizard.shopsync.domain.crypto.KeyParams
import io.github.lumberwizard.shopsync.domain.crypto.LinkKey
import io.github.lumberwizard.shopsync.domain.crypto.SealedFields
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

/** A household with its sealed fields already opened by the web app (empty where they couldn't be). */
@JsExport
class WebHousehold(
    val id: String,
    val name: String,
    val members: Array<WebMember>,
    val recoveryCode: String,
    val keyVersion: Int,
    /** `[version, sealed key]` pairs. */
    val keyChain: Array<WebKeyChainEntry>,
    val recoveryId: String,
    val memberKeys: Array<WebMemberKey>,
    val rotationNeeded: Boolean,
)

@JsExport
class WebKeyChainEntry(
    val version: Int,
    val sealed: String,
)

@JsExport
class WebMemberKey(
    val uid: String,
    val publicKey: String,
)

@JsExport
class WebUser(
    val householdId: String?,
)

@JsExport
class WebInvite(
    val householdId: String,
    /** Epoch milliseconds, or null for a recovery code. */
    val expiresAtMillis: Double?,
    val expired: Boolean,
    val wrappedKey: String?,
)

/** A household key from a join link's fragment. */
@JsExport
class WebLinkKey(
    val version: Int,
    /** base64url, 32 bytes. */
    val key: String,
)

@JsExport
fun parseUser(data: Any?): WebUser = WebUser(HouseholdSchema.user(documentMap(data)).householdId)

/** Null when the document doesn't exist ([data] undefined). */
@JsExport
fun parseHousehold(id: String, data: Any?): WebHousehold? = HouseholdSchema.household(id, documentMap(data))?.toWeb()

@JsExport
fun parseInvite(data: Any?, nowMillis: Double): WebInvite? {
    val invite = HouseholdSchema.invite(documentMap(data)) ?: return null
    return WebInvite(
        invite.householdId,
        invite.expiresAtMillis?.toDouble(),
        invite.isExpired(nowMillis.toLong()),
        invite.wrappedKey,
    )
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

    /** [key] is `<version>.<base64url key>` as [WebLinkKey] encodes it, or null for a link without one. */
    fun buildLink(code: String, host: String, version: Int, key: String?): String =
        JoinLink.build(code, host, key?.let { LinkKey.parse("$version.$it") })

    /** The invite code in a link, a pasted message or typed text; null if there is none. */
    fun parseLink(text: String): String? = JoinLink.parse(text)

    /** The household key in a join link's fragment; null if it has none or it's malformed. */
    fun parseLinkKey(text: String): WebLinkKey? =
        JoinLink.parseKey(text)?.let { WebLinkKey(it.version, Base64Url.encode(it.key)) }
}

/** The shared format of sealed values (see the domain's crypto package); WebCrypto does the cryptography. */
@JsExport
object Sealing {
    const val NONCE_BYTES: Int = Envelope.NONCE_BYTES
    const val INVITE_SALT: String = KeyParams.INVITE_SALT
    const val INVITE_ITERATIONS: Int = KeyParams.INVITE_ITERATIONS
    const val INVITE_DERIVED_BYTES: Int = KeyParams.INVITE_DERIVED_BYTES

    val householdFields: Array<String> = SealedFields.HOUSEHOLD.toTypedArray()
    val householdMaps: Array<String> = SealedFields.HOUSEHOLD_MAPS.toTypedArray()

    fun fieldsOf(collection: String): Array<String> = SealedFields.of(collection).toTypedArray()

    fun isSealed(value: Any?): Boolean = Envelope.isSealed(value)

    /** The key version of a well-formed envelope, or -1. */
    fun versionOf(value: String): Int = Envelope.parse(value)?.keyVersion ?: -1

    fun maxLength(plainChars: Int): Int = Envelope.maxLength(plainChars)

    fun fieldAad(householdId: String, collection: String, docId: String, field: String): String =
        Aad.field(householdId, collection, docId, field)

    fun householdAad(householdId: String, field: String): String = Aad.householdField(householdId, field)

    fun inviteAad(inviteId: String): String = Aad.inviteKey(inviteId)

    fun memberKeyAad(householdId: String, uid: String): String = Aad.memberKey(householdId, uid)

    fun memberKeyInfo(householdId: String, uid: String): String = KeyParams.memberKeyInfo(householdId, uid)
}

private fun Household.toWeb() =
    WebHousehold(
        id = id,
        name = name,
        members = members.map { WebMember(it.uid, it.name) }.toTypedArray(),
        recoveryCode = recoveryCode,
        keyVersion = keys.keyVersion,
        keyChain = keys.keyChain.map { (v, sealed) -> WebKeyChainEntry(v, sealed) }.toTypedArray(),
        recoveryId = keys.recoveryId,
        memberKeys = keys.memberKeys.map { (uid, key) -> WebMemberKey(uid, key) }.toTypedArray(),
        rotationNeeded = keys.rotationNeeded,
    )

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

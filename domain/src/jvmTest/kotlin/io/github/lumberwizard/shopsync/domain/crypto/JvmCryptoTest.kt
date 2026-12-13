package io.github.lumberwizard.shopsync.domain.crypto

import io.github.lumberwizard.shopsync.domain.schema.HouseholdCollections
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JvmCryptoTest {
    @Test fun sealsExactlyLikeWebCrypto() {
        for (vector in Vectors.list("seal")) {
            val sealed =
                JvmCrypto.seal(
                    Vectors.bytes(vector["key"]),
                    1,
                    (vector["plaintext"] as String).encodeToByteArray(),
                    vector["aad"] as String,
                    Vectors.bytes(vector["nonce"]),
                )
            assertEquals(vector["sealed"], sealed)
            val envelope = assertNotNull(Envelope.parse(sealed))
            val opened = JvmCrypto.openText(Vectors.bytes(vector["key"]), envelope, vector["aad"] as String)
            assertEquals(vector["plaintext"], opened)
        }
    }

    @Test fun aValueOpensOnlyInItsOwnPlace() {
        val key = JvmCrypto.newKey()
        val sealed = Envelope.parse(JvmCrypto.sealText(key, 1, "Milk", "shopsync/1/h/items/a/name"))!!
        assertEquals("Milk", JvmCrypto.openText(key, sealed, "shopsync/1/h/items/a/name"))
        assertNull(JvmCrypto.openText(key, sealed, "shopsync/1/h/items/b/name"))
        assertNull(JvmCrypto.openText(JvmCrypto.newKey(), sealed, "shopsync/1/h/items/a/name"))
        val tampered = sealed.payload.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertNull(JvmCrypto.openText(key, Envelope(1, tampered), "shopsync/1/h/items/a/name"))
    }

    @Test fun invitesDeriveTheSameIdAndKeyAsWebCrypto() {
        val vector = Vectors.obj("invite")
        val secret = JvmCrypto.deriveInvite(vector.getValue("code"))
        assertEquals(vector["id"], secret.id)
        assertEquals(KeyParams.INVITE_ID_LENGTH, secret.id.length)
        assertContentEquals(Vectors.bytes(vector["wrapKey"]), secret.wrapKey)
        val key = assertNotNull(KeyChain.unwrapInvite(secret, vector.getValue("wrappedKey")))
        assertEquals(1, key.version)
        assertContentEquals(Vectors.bytes(vector["householdKey"]), key.key)
    }

    @Test fun hkdfMatchesWebCrypto() {
        val vector = Vectors.obj("hkdf")
        assertContentEquals(
            Vectors.bytes(vector["okm"]),
            MemberKeys.hkdf(Vectors.bytes(vector["ikm"]), vector.getValue("info").encodeToByteArray()),
        )
    }

    @Test fun opensAKeyWebCryptoDeliveredToThisDevice() {
        val vector = Vectors.obj("memberKey")
        val wrap = MemberKeyWrap(2, vector.getValue("ephemeralPublicKey"), vector.getValue("sealedKey"))
        val private = MemberKeys.privateKey(Vectors.bytes(vector["memberPrivateKey"]))
        val key = MemberKeys.unwrapForMember(vector.getValue("householdId"), vector.getValue("uid"), private, wrap)
        assertContentEquals(Vectors.bytes(vector["householdKey"]), key)
        // Delivered to someone else, it doesn't open.
        assertNull(MemberKeys.unwrapForMember(vector.getValue("householdId"), "other", private, wrap))
    }

    @Test fun deliversAKeyToAnotherDevice() {
        val device = MemberKeys.newDeviceKeyPair()
        val key = JvmCrypto.newKey()
        val publicKey = assertNotNull(MemberKeys.publicKey(MemberKeys.publicKeyText(device.public)))
        val wrap = MemberKeys.wrapForMember("h", "u", publicKey, 3, key)
        assertEquals(3, wrap.keyVersion)
        assertContentEquals(key, MemberKeys.unwrapForMember("h", "u", device.private, wrap))
        assertNull(MemberKeys.unwrapForMember("h", "u", MemberKeys.newDeviceKeyPair().private, wrap))
        assertNull(MemberKeys.publicKey("not a key"))
    }

    @Test fun theKeyChainOpensOlderKeys() {
        val vector = Vectors.obj("keyChain")
        val hid = vector.getValue("householdId")
        val newer = Vectors.bytes(vector["newerKey"])
        val keys = KeyChain.extend(hid, mapOf(2 to newer), mapOf(1 to vector.getValue("sealed")))
        assertContentEquals(Vectors.bytes(vector["olderKey"]), keys[1])
        // A chain entry for another household doesn't open.
        assertEquals(setOf(2), KeyChain.extend("other", mapOf(2 to newer), mapOf(1 to vector.getValue("sealed"))).keys)
    }

    @Test fun documentsSealOnlyTheirTextFields() {
        val cipher = DocCipher("h", mapOf(1 to JvmCrypto.newKey(), 2 to JvmCrypto.newKey()))
        assertEquals(2, cipher.currentVersion)
        val fields = mapOf("name" to "חלב", "note" to "3%", "purchaseCount" to 0, "storeRules" to emptyList<Any>())
        val sealed = cipher.sealFields(HouseholdCollections.ITEMS, "i1", fields)
        assertTrue((sealed["name"] as String).startsWith("e1.2:"))
        assertTrue((sealed["note"] as String).startsWith("e1.2:"))
        assertEquals(0, sealed["purchaseCount"])
        assertEquals(fields, cipher.openFields(HouseholdCollections.ITEMS, "i1", sealed))
        // Moved to another item, or written in plaintext, it's unreadable.
        assertNull(cipher.openFields(HouseholdCollections.ITEMS, "i2", sealed))
        assertNull(cipher.openFields(HouseholdCollections.ITEMS, "i1", fields))
        // Store names are sealed, store kinds aren't.
        val store = cipher.sealFields(HouseholdCollections.STORES, "s", mapOf("name" to "Pharmacy", "kind" to "STORE"))
        assertNotEquals("Pharmacy", store["name"])
        assertEquals("STORE", store["kind"])
    }

    @Test fun householdsSealTheirNameRecoveryCodeAndMembers() {
        val cipher = DocCipher("h", mapOf(1 to JvmCrypto.newKey()))
        val plain =
            mapOf("name" to "Home", "members" to mapOf("u1" to "Dana"), "recoveryCode" to "ABCD", "keyVersion" to 1)
        val created = cipher.sealHousehold(plain)
        assertTrue((created["members"] as Map<*, *>)["u1"].toString().startsWith("e1.1:"))
        assertEquals(plain, cipher.openHousehold(created))
        // An update's single member entry seals under the same AAD as the map entry.
        val update = cipher.sealHousehold(mapOf("members.u2" to "Yoni"))
        val merged = created + ("members" to (created["members"] as Map<*, *>) + ("u2" to update["members.u2"]))
        assertEquals(mapOf("u1" to "Dana", "u2" to "Yoni"), cipher.openHousehold(merged)["members"])
        // Without the key, text opens to null.
        assertEquals(mapOf("u1" to null), DocCipher("h", emptyMap()).openHousehold(created)["members"])
    }

    @Test fun aWorstCaseValueFitsTheRulesBound() {
        val key = JvmCrypto.newKey()
        val longest = "א".repeat(40).replace("אא", "😀") // 4-byte pairs and 2-byte letters
        val sealed = JvmCrypto.sealText(key, 123_456_789, "€".repeat(40), "a")
        assertTrue(sealed.length <= Envelope.maxLength(40))
        assertTrue(JvmCrypto.sealText(key, 1, longest, "a").length <= Envelope.maxLength(longest.length))
    }
}

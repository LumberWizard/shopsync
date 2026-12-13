package io.github.lumberwizard.shopsync.domain.crypto

import io.github.lumberwizard.shopsync.domain.household.JoinLink
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SealedFormatTest {
    @Test fun base64UrlMatchesRfc4648WithoutPadding() {
        val cases =
            listOf("" to "", "f" to "Zg", "fo" to "Zm8", "foo" to "Zm9v", "foob" to "Zm9vYg", "fooba" to "Zm9vYmE")
        for ((plain, encoded) in cases) {
            assertEquals(encoded, Base64Url.encode(plain.encodeToByteArray()))
            assertEquals(plain, Base64Url.decode(encoded)?.decodeToString())
        }
        val all = ByteArray(256) { it.toByte() }
        assertContentEquals(all, Base64Url.decode(Base64Url.encode(all)))
        assertEquals("-_8", Base64Url.encode(byteArrayOf(-5, -1)))
    }

    @Test fun base64UrlRefusesWhatIsntCanonical() {
        assertNull(Base64Url.decode("Zm9v="))
        assertNull(Base64Url.decode("Zm+v"))
        assertNull(Base64Url.decode("Z"))
        assertNull(Base64Url.decode("Zh")) // leftover bits set
        assertNull(Base64Url.decode("שלום"))
    }

    @Test fun envelopesRoundTrip() {
        val payload = ByteArray(40) { it.toByte() }
        val text = Envelope(7, payload).encode()
        assertTrue(text.startsWith("e1.7:"))
        assertEquals(Envelope(7, payload), Envelope.parse(text))
        assertTrue(Envelope.isSealed(text))
        assertFalse(Envelope.isSealed("Milk"))
        assertFalse(Envelope.isSealed(null))
    }

    @Test fun malformedEnvelopesDontParse() {
        assertNull(Envelope.parse("Milk"))
        assertNull(Envelope.parse("e1.0:AAAA"))
        assertNull(Envelope.parse("e1.1:" + Base64Url.encode(ByteArray(27))))
        assertNull(Envelope.parse("e2.1:" + Base64Url.encode(ByteArray(40))))
        assertNull(Envelope.parse("e1.1:" + Base64Url.encode(ByteArray(40)) + "="))
        assertNotNull(Envelope.parse("e1.1:" + Base64Url.encode(ByteArray(28))))
    }

    @Test fun theLengthBoundCoversTheWorstCase() {
        // 40 characters of 3 UTF-8 bytes each, with a 9-digit key version.
        val payload = Envelope.NONCE_BYTES + Envelope.TAG_BYTES + 120
        val worst = Envelope(999_999_999, ByteArray(payload)).encode()
        assertEquals(Envelope.maxLength(40), worst.length)
    }

    @Test fun aadBindsHouseholdCollectionDocumentAndField() {
        assertEquals("shopsync/1/h/items/i/name", Aad.field("h", "items", "i", "name"))
        assertEquals("shopsync/1/h/households/h/members.u", Aad.householdField("h", "members.u"))
        assertEquals("shopsync/1/invites/abc/wrappedKey", Aad.inviteKey("abc"))
        assertEquals("shopsync/1/h/keys/u/key", Aad.memberKey("h", "u"))
    }

    @Test fun joinLinksCarryTheKeyInTheirFragment() {
        val key = LinkKey(3, ByteArray(32) { it.toByte() })
        val link = JoinLink.build("7KQ2M9XD4T1B", "shopsync-dev.web.app", key)
        assertEquals("https://shopsync-dev.web.app/join?code=7KQ2M9XD4T1B#k=3.${Base64Url.encode(key.key)}", link)
        assertEquals("7KQ2M9XD4T1B", JoinLink.parse(link))
        assertEquals(key, JoinLink.parseKey("Join us: $link"))
        assertNull(JoinLink.parseKey(JoinLink.build("7KQ2M9XD4T1B", "h")))
        assertNull(JoinLink.parseKey("https://h/join?code=7KQ2M9XD4T1B#k=1.short"))
    }
}

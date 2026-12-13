package io.github.lumberwizard.shopsync.domain.crypto

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** An invite or recovery code's derived secrets (see [KeyParams]). */
class InviteSecret(
    /** The invite's document id. */
    val id: String,
    /** Seals the household key in the invite's `wrappedKey`. */
    val wrapKey: ByteArray,
)

/** A household key delivered to one member device: what `households/{hid}/keys/{uid}` holds. */
data class MemberKeyWrap(
    val keyVersion: Int,
    val ephemeralKey: String,
    val sealedKey: String,
)

/**
 * The cryptography of the shared format on the JVM (and so on Android): AES-256-GCM envelopes and PBKDF2 for codes;
 * [MemberKeys] delivers keys to members. The web app does the same with WebCrypto; both check
 * domain/crypto-vectors.json.
 */
object JvmCrypto {
    private val random = SecureRandom()
    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val TAG_BITS = Envelope.TAG_BYTES * 8

    fun newKey(): ByteArray = ByteArray(Envelope.KEY_BYTES).also(random::nextBytes)

    fun seal(
        key: ByteArray,
        keyVersion: Int,
        plaintext: ByteArray,
        aad: String,
        nonce: ByteArray = ByteArray(Envelope.NONCE_BYTES).also(random::nextBytes),
    ): String {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad.encodeToByteArray())
        return Envelope(keyVersion, nonce + cipher.doFinal(plaintext)).encode()
    }

    /** Null if [envelope] doesn't open with [key] and [aad]: the wrong key, field or document, or tampering. */
    fun open(key: ByteArray, envelope: Envelope, aad: String): ByteArray? {
        val cipher = Cipher.getInstance(AES_GCM)
        val nonce = envelope.payload.copyOfRange(0, Envelope.NONCE_BYTES)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad.encodeToByteArray())
        return try {
            cipher.doFinal(envelope.payload, Envelope.NONCE_BYTES, envelope.payload.size - Envelope.NONCE_BYTES)
        } catch (expected: AEADBadTagException) {
            null
        }
    }

    fun sealText(key: ByteArray, keyVersion: Int, text: String, aad: String): String =
        seal(key, keyVersion, text.encodeToByteArray(), aad)

    fun openText(key: ByteArray, envelope: Envelope, aad: String): String? = open(key, envelope, aad)?.decodeToString()

    /** [code] must already be normalized (InviteCode.normalize). Slow on purpose: about 600,000 HMACs. */
    fun deriveInvite(code: String): InviteSecret {
        val spec =
            PBEKeySpec(
                code.toCharArray(),
                KeyParams.INVITE_SALT.encodeToByteArray(),
                KeyParams.INVITE_ITERATIONS,
                KeyParams.INVITE_DERIVED_BYTES * 8,
            )
        val derived = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val half = KeyParams.INVITE_DERIVED_BYTES / 2
        return InviteSecret(Base64Url.encode(derived.copyOfRange(half, derived.size)), derived.copyOfRange(0, half))
    }
}

/**
 * Delivering household keys to member devices: each device has an ECDH P-256 key pair, and a key for it is sealed
 * under HKDF-SHA256 of the secret it shares with a fresh ephemeral pair (see KeyParams.memberKeyInfo).
 */
object MemberKeys {
    private const val HMAC = "HmacSHA256"
    private const val EC_CURVE = "secp256r1"

    fun newDeviceKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(EC_CURVE)) }.generateKeyPair()

    /** The form stored in `memberKeys` and `epk`: base64url of the X.509 SubjectPublicKeyInfo. */
    fun publicKeyText(key: PublicKey): String = Base64Url.encode(key.encoded)

    fun publicKey(text: String): PublicKey? =
        Base64Url.decode(text)?.let { bytes ->
            try {
                KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
            } catch (expected: GeneralSecurityException) {
                null
            }
        }

    fun privateKey(pkcs8: ByteArray): PrivateKey =
        KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(pkcs8))

    /** Seals household key [key] (version [keyVersion]) so only the device with [memberPublicKey]'s pair opens it. */
    fun wrapForMember(
        householdId: String,
        uid: String,
        memberPublicKey: PublicKey,
        keyVersion: Int,
        key: ByteArray,
    ): MemberKeyWrap {
        val ephemeral = newDeviceKeyPair()
        val wrapKey = memberWrapKey(householdId, uid, ephemeral.private, memberPublicKey)
        val sealed = JvmCrypto.seal(wrapKey, keyVersion, key, aad(householdId, uid))
        return MemberKeyWrap(keyVersion, publicKeyText(ephemeral.public), sealed)
    }

    fun unwrapForMember(
        householdId: String,
        uid: String,
        devicePrivateKey: PrivateKey,
        wrap: MemberKeyWrap,
    ): ByteArray? {
        val ephemeral = publicKey(wrap.ephemeralKey)
        val envelope = Envelope.parse(wrap.sealedKey)?.takeIf { it.keyVersion == wrap.keyVersion }
        val wrapKey =
            ephemeral?.let {
                try {
                    memberWrapKey(householdId, uid, devicePrivateKey, it)
                } catch (expected: GeneralSecurityException) {
                    null
                }
            }
        if (envelope == null || wrapKey == null) return null
        return JvmCrypto.open(wrapKey, envelope, aad(householdId, uid))?.takeIf { it.size == Envelope.KEY_BYTES }
    }

    private fun aad(householdId: String, uid: String) = Aad.memberKey(householdId, uid)

    private fun memberWrapKey(householdId: String, uid: String, private: PrivateKey, public: PublicKey): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(private)
        agreement.doPhase(public, true)
        return hkdf(agreement.generateSecret(), KeyParams.memberKeyInfo(householdId, uid).encodeToByteArray())
    }

    /** HKDF-SHA256 (RFC 5869) with an empty salt, for one 32-byte output block. */
    fun hkdf(ikm: ByteArray, info: ByteArray): ByteArray {
        val extract = Mac.getInstance(HMAC)
        // An empty salt means HashLen zero bytes; javax refuses an empty key, and HMAC pads with zeros anyway.
        extract.init(SecretKeySpec(ByteArray(Envelope.KEY_BYTES), HMAC))
        val prk = extract.doFinal(ikm)
        val expand = Mac.getInstance(HMAC)
        expand.init(SecretKeySpec(prk, HMAC))
        return expand.doFinal(info + byteArrayOf(1))
    }
}

package io.github.lumberwizard.shopsync.data.crypto

import io.github.lumberwizard.shopsync.domain.crypto.Base64Url

/** A device key pair as stored: PKCS#8 private and X.509 public encodings. */
class DeviceKeyBytes(
    val privateKey: ByteArray,
    val publicKey: ByteArray,
)

/** Everything the keyring holds, and its plain-text form (encrypted as a whole before it's written). */
data class KeyringData(
    val devices: Map<String, DeviceKeyBytes> = emptyMap(),
    val households: Map<String, Map<Int, ByteArray>> = emptyMap(),
) {
    /** One entry per line: `device <uid> <private> <public>` or `household <id> <version> <key>`, base64url. */
    fun encode(): String =
        buildString {
            devices.forEach { (uid, keys) ->
                appendLine("$DEVICE $uid ${Base64Url.encode(keys.privateKey)} ${Base64Url.encode(keys.publicKey)}")
            }
            households.forEach { (id, keys) ->
                keys.forEach { (version, key) -> appendLine("$HOUSEHOLD $id $version ${Base64Url.encode(key)}") }
            }
        }

    companion object {
        private const val DEVICE = "device"
        private const val HOUSEHOLD = "household"
        private const val FIELDS = 4

        /** Lines that don't parse are skipped, so one bad entry can't lose the rest. */
        fun decode(text: String): KeyringData {
            val devices = mutableMapOf<String, DeviceKeyBytes>()
            val households = mutableMapOf<String, MutableMap<Int, ByteArray>>()
            for (parts in text.lineSequence().map { it.split(' ') }.filter { it.size == FIELDS }) {
                val (kind, id, third, fourth) = parts
                val last = Base64Url.decode(fourth) ?: continue
                when (kind) {
                    DEVICE -> Base64Url.decode(third)?.let { devices[id] = DeviceKeyBytes(it, last) }
                    HOUSEHOLD -> third.toIntOrNull()?.let { households.getOrPut(id) { mutableMapOf() }[it] = last }
                }
            }
            return KeyringData(devices, households)
        }
    }
}

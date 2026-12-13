package io.github.lumberwizard.shopsync.data.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KeyringDataTest {
    private val data =
        KeyringData(
            devices = mapOf("uid1" to DeviceKeyBytes(byteArrayOf(1, 2, 3), byteArrayOf(4, 5))),
            households = mapOf("h1" to mapOf(1 to ByteArray(32) { 7 }, 2 to ByteArray(32) { 9 })),
        )

    @Test
    fun `encoding round-trips`() {
        val decoded = KeyringData.decode(data.encode())
        val device = decoded.devices.getValue("uid1")
        assertContentEquals(byteArrayOf(1, 2, 3), device.privateKey)
        assertContentEquals(byteArrayOf(4, 5), device.publicKey)
        assertEquals(setOf(1, 2), decoded.households.getValue("h1").keys)
        assertContentEquals(ByteArray(32) { 9 }, decoded.households.getValue("h1").getValue(2))
    }

    @Test
    fun `bad lines are skipped and the rest kept`() {
        val text = listOf("garbage", "household h1 x AAAA", data.encode(), "device u2 !!! AAAA").joinToString("\n")
        val decoded = KeyringData.decode(text)
        assertEquals(setOf("uid1"), decoded.devices.keys)
        assertEquals(setOf(1, 2), decoded.households.getValue("h1").keys)
    }

    @Test
    fun `an empty keyring encodes to nothing`() {
        assertTrue(KeyringData().encode().isEmpty())
        assertTrue(KeyringData.decode("").households.isEmpty())
    }
}

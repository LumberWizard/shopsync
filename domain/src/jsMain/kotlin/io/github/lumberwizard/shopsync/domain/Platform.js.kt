package io.github.lumberwizard.shopsync.domain

import org.khronos.webgl.Uint32Array
import org.khronos.webgl.get
import kotlin.random.Random

internal actual fun decompose(text: String): String = text.asDynamic().normalize("NFD").unsafeCast<String>()

internal actual fun secureRandom(): Random = CryptoRandom

/** `crypto.getRandomValues`, available in browsers and in Node 19+. */
private object CryptoRandom : Random() {
    private const val INT_BITS = 32

    override fun nextBits(bitCount: Int): Int {
        val buffer = Uint32Array(1)
        js("globalThis.crypto").getRandomValues(buffer)
        val value = buffer[0]
        return if (bitCount == 0) 0 else value.ushr(INT_BITS - bitCount)
    }
}

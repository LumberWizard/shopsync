package io.github.lumberwizard.shopsync.domain.crash

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CrashSignatureTest {
    private fun frame(method: String, line: Int) = StackTraceElement("io.github.App", method, "App.kt", line)

    private fun crash(message: String, vararg frames: StackTraceElement) =
        IllegalStateException(message).apply { stackTrace = arrayOf(*frames) }

    @Test fun `same type and frames give the same signature, regardless of message and line numbers`() {
        val a = crash("first", frame("load", 10), frame("onCreate", 20))
        val b = crash("second", frame("load", 11), frame("onCreate", 25))
        assertEquals(CrashSignature.of(a), CrashSignature.of(b))
        assertEquals(12, CrashSignature.of(a).length)
    }

    @Test fun `different frames give different signatures`() {
        assertNotEquals(
            CrashSignature.of(crash("x", frame("load", 1))),
            CrashSignature.of(crash("x", frame("save", 1))),
        )
    }

    @Test fun `uses the root cause, and survives a self-referencing cause chain`() {
        val root = crash("root", frame("parse", 1))
        val wrapped = RuntimeException("wrapper", root).apply { stackTrace = arrayOf(frame("outer", 1)) }
        assertEquals(CrashSignature.of(root), CrashSignature.of(wrapped))
        val selfCaused =
            object : RuntimeException("loop") {
                override val cause: Throwable get() = this
            }
        assertEquals(12, CrashSignature.of(selfCaused).length)
    }
}

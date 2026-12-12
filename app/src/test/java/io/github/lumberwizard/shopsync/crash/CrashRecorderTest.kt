package io.github.lumberwizard.shopsync.crash

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CrashRecorderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var now = 1_000L
    private val recorder by lazy { CrashRecorder(folder.root.resolve("crashes"), "android: 35", clock = { now++ }) }

    @Test
    fun `a report holds the signature, device info and trace`() {
        val file = assertNotNull(recorder.record(IllegalStateException("boom")))
        val text = file.readText()
        assertTrue(text.startsWith("signature: "))
        assertTrue("android: 35" in text)
        assertTrue("IllegalStateException: boom" in text)
    }

    @Test
    fun `only the newest reports are kept`() {
        repeat(CrashRecorder.MAX_REPORTS + 3) { recorder.record(RuntimeException("crash $it")) }
        val pending = recorder.pending()
        assertEquals(CrashRecorder.MAX_REPORTS, pending.size)
        assertTrue("crash 12" in pending.last().readText())
    }
}

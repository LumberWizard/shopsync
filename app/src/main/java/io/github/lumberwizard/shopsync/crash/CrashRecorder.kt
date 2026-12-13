package io.github.lumberwizard.shopsync.crash

import io.github.lumberwizard.shopsync.domain.crash.CrashSignature
import java.io.File
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Saves uncaught exceptions to [directory] so they can be offered as GitHub issues on the next launch
 * (milestone 5). Only the stack trace and [deviceInfo] are stored: no list contents or names.
 */
class CrashRecorder(
    private val directory: File,
    private val deviceInfo: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            // Whatever happens while recording, the platform's handler must still run, or the app hangs.
            try {
                record(throwable)
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    /** Writes one report; returns the file, or null if it couldn't be written. Never throws. */
    fun record(throwable: Throwable): File? {
        val signature = CrashSignature.of(throwable)
        val trace = StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }.toString()
        val file = File(directory, "${clock()}-$signature.txt")
        return try {
            directory.mkdirs()
            file.writeText(listOf("signature: $signature", deviceInfo, "", trace).joinToString(System.lineSeparator()))
            prune()
            file
        } catch (expected: IOException) {
            null
        }
    }

    /** Pending reports, oldest first. */
    fun pending(): List<File> =
        directory
            .listFiles { file -> file.isFile && file.name.endsWith(".txt") }
            .orEmpty()
            .sortedBy { it.name }

    /** Keeps the newest [MAX_REPORTS] so a crash loop can't fill the disk. */
    private fun prune() {
        pending().dropLast(MAX_REPORTS).forEach { it.delete() }
    }

    companion object {
        const val MAX_REPORTS = 10
    }
}

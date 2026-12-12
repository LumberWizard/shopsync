package io.github.lumberwizard.shopsync.domain.crash

import java.security.MessageDigest
import java.util.Locale

/**
 * A short, stable id for "the same crash": the root cause's type and its top stack frames, without line numbers, so
 * small edits elsewhere in a file don't split one crash into many reports.
 */
object CrashSignature {
    private const val FRAMES = 5
    private const val MAX_CAUSE_DEPTH = 20
    private const val LENGTH = 12

    fun of(throwable: Throwable): String {
        val root =
            generateSequence(throwable) { current -> current.cause?.takeIf { it !== current } }
                .take(MAX_CAUSE_DEPTH)
                .last()
        val parts =
            listOf(root.javaClass.name) + root.stackTrace.take(FRAMES).map { "${it.className}.${it.methodName}" }
        val digest = MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\n").toByteArray())
        return digest.joinToString("") { "%02x".format(Locale.ROOT, it) }.take(LENGTH)
    }
}

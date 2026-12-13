package io.github.lumberwizard.shopsync.domain

import kotlin.random.Random

/** Unicode canonical decomposition (NFD). */
internal expect fun decompose(text: String): String

/** A cryptographically secure random source. */
internal expect fun secureRandom(): Random

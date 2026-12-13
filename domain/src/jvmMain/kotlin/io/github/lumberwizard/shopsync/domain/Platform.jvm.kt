package io.github.lumberwizard.shopsync.domain

import java.security.SecureRandom
import java.text.Normalizer
import kotlin.random.Random
import kotlin.random.asKotlinRandom

internal actual fun decompose(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)

internal actual fun secureRandom(): Random = SecureRandom().asKotlinRandom()

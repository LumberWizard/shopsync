package io.github.lumberwizard.shopsync.domain.household

/** The `shopsync://join?code=…` link carried by invite QR codes and shared invite messages. */
object JoinLink {
    const val SCHEME: String = "shopsync"
    const val HOST: String = "join"
    const val CODE_PARAM: String = "code"

    private val linkPattern = Regex("""$SCHEME://$HOST\?$CODE_PARAM=([0-9A-Za-z-]+)""", RegexOption.IGNORE_CASE)
    private val groupedCodePattern = Regex("""\b[0-9A-Za-z]{4}(?:-[0-9A-Za-z]{4}){2,3}\b""")

    fun build(code: String): String = "$SCHEME://$HOST?$CODE_PARAM=$code"

    /**
     * The invite code in scanned or pasted text: a join link anywhere in it (e.g. a whole shared message), a
     * grouped code in it, or the text itself as a bare code. Null if none of those is a valid code.
     */
    fun parse(text: String): String? {
        val candidate =
            linkPattern.find(text)?.groupValues?.get(1)
                ?: groupedCodePattern.find(text)?.value
                ?: text
        return InviteCode.normalize(candidate)
    }
}

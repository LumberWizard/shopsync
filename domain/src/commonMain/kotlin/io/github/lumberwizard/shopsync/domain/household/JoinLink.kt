package io.github.lumberwizard.shopsync.domain.household

/**
 * Invite links carried by QR codes and shared messages: `https://<site>/join?code=…`, which opens the app where it's
 * installed (Android App Links) and the web app everywhere else. The older `shopsync://join?code=…` form is still
 * read.
 */
object JoinLink {
    const val PATH: String = "join"
    const val CODE_PARAM: String = "code"
    const val LEGACY_SCHEME: String = "shopsync"

    private val linkPattern =
        Regex(
            """(?:https://[A-Za-z0-9.-]+/|$LEGACY_SCHEME://)$PATH/?\?$CODE_PARAM=([0-9A-Za-z-]+)""",
            RegexOption.IGNORE_CASE,
        )
    private val groupedCodePattern = Regex("""\b[0-9A-Za-z]{4}(?:-[0-9A-Za-z]{4}){2,3}\b""")

    /** [host] is the web app's host name, e.g. `shopsync-dev.web.app`. */
    fun build(code: String, host: String): String = "https://$host/$PATH?$CODE_PARAM=$code"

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

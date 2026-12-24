package com.example.data.security

/**
 * Redacts GitHub tokens and Authorization header values from logs and error messages.
 */
object TokenRedactor {
    private val TOKEN_REGEX = Regex(
        """(gh[pousr]_[A-Za-z0-9_]{10,}|github_pat_[A-Za-z0-9_]{20,}|(Bearer|token)\s+[A-Za-z0-9_\-\.]{10,})""",
        RegexOption.IGNORE_CASE
    )

    @Volatile
    private var activeToken: String? = null

    fun setActiveToken(token: String?) {
        activeToken = token?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun redact(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        var out = input
        val token = activeToken
        if (!token.isNullOrEmpty() && out.contains(token)) {
            out = out.replace(token, "[REDACTED]")
        }
        return TOKEN_REGEX.replace(out, "[REDACTED]")
    }

    fun maskToken(token: String?): String {
        val clean = token?.trim().orEmpty()
        if (clean.isEmpty()) return "Not configured"
        if (clean.length <= 10) return "••••••••••"
        val prefix = clean.take(4)
        val suffix = clean.takeLast(4)
        return "$prefix••••••••$suffix"
    }
}

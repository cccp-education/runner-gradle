package runner.distribution

import java.io.File

/**
 * GBL-002-1 — TikTok OAuth credentials, loaded from a **gitignored**
 * `tiktok.yaml` (D6: secrets never in code, redacted in logs).
 *
 * The Content Posting API authenticates with a user access token; `open_id` and
 * `privacy_level` come from the same file. A missing token degrades the
 * publication (never a build failure unless the caller opts into `strict`).
 */
data class TikTokCredentials(
    val accessToken: String,
    val openId: String = "",
    val privacyLevel: String = "SELF_ONLY",
) {
    fun canPublish(): Boolean = missingFields().isEmpty()

    /** Names of the missing fields (never their values) — actionable, secret-free. */
    fun missingFields(): List<String> = buildList { if (accessToken.isBlank()) add("access_token") }

    override fun toString(): String = "TikTokCredentials(accessToken=***, openId=$openId, privacyLevel=$privacyLevel)"
}

/** Reads the gitignored `tiktok.yaml` (simple `key: value`, `#` comments). */
object TikTokCredentialsLoader {
    fun load(file: File?): TikTokCredentials? {
        if (file == null || !file.isFile) return null
        val values = linkedMapOf<String, String>()
        file.readLines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val separator = trimmed.indexOf(':')
            if (separator <= 0) return@forEach
            val key = trimmed.substring(0, separator).trim().lowercase().replace('-', '_')
            val value = trimmed.substring(separator + 1).trim().removeSurrounding("\"")
            if (key.isNotEmpty() && value.isNotEmpty()) values[key] = value
        }
        val token = values["access_token"] ?: values["token"] ?: return null
        return TikTokCredentials(
            accessToken = token,
            openId = values["open_id"].orEmpty(),
            privacyLevel = values["privacy_level"] ?: "SELF_ONLY",
        )
    }
}

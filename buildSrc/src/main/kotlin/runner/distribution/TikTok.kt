package runner.distribution

import java.io.File

/**
 * GBL-002-1 — the neutral TikTok publication input, built from a
 * `CampaignBundle` manifest entry (`{language, platform, videoFile, metadata}`).
 *
 * The distribution layer never re-crops or re-encodes: the video file is the one
 * produced by capsule (CAP-VIRAL), and the metadata is the one authored by
 * bakery (GBL-006).
 */
data class TikTokPublication(
    val videoFile: File,
    val title: String,
    val caption: String = "",
    val hashtags: List<String> = emptyList(),
)

/** Outcome of one TikTok publication attempt (the publisher never throws). */
sealed interface TikTokPublicationResult {
    data class Published(
        val publishId: String,
        val status: String,
    ) : TikTokPublicationResult

    data class Degraded(
        val reason: String,
    ) : TikTokPublicationResult

    data class Failed(
        val reason: String,
    ) : TikTokPublicationResult
}

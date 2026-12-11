package runner.distribution

/**
 * GBL-002-3 — one read-only publication metric, correlated on the
 * `CampaignBundle` identity (`platform|language|videoFile`).
 */
data class PublicationMetric(
    val campaignKey: String,
    val platform: String,
    val language: String,
    val videoFile: String,
    val status: String,
    val publishId: String = "",
)

/**
 * GBL-002-3 — read-only aggregate exposed to ALGER / Brooklin Flow.
 *
 * A dashboard never decides: it displays. No content decision, no write, no
 * re-publication — only counts and the ordered publication list.
 */
data class CampaignAnalyticsSummary(
    val total: Int,
    val published: Int,
    val degraded: Int,
    val failed: Int,
    val byPlatform: Map<String, Int>,
    val byLanguage: Map<String, Int>,
    val publications: List<PublicationMetric>,
)

/** Pure aggregation of publication reports (deterministic order). */
object CampaignAnalytics {
    fun aggregate(metrics: List<PublicationMetric>): CampaignAnalyticsSummary {
        val ordered =
            metrics.sortedWith(
                compareBy({ it.platform.uppercase() }, { it.language.lowercase() }, { it.campaignKey }),
            )
        return CampaignAnalyticsSummary(
            total = ordered.size,
            published = ordered.count { it.status.equals("PUBLISHED", ignoreCase = true) },
            degraded = ordered.count { it.status.equals("DEGRADED", ignoreCase = true) },
            failed = ordered.count { it.status.equals("FAILED", ignoreCase = true) },
            byPlatform = ordered.groupingBy { it.platform.uppercase() }.eachCount().toSortedMap(),
            byLanguage = ordered.groupingBy { it.language.lowercase() }.eachCount().toSortedMap(),
            publications = ordered,
        )
    }
}

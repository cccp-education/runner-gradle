package runner.distribution

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class CampaignAnalyticsTest {
    private fun metric(
        platform: String,
        language: String,
        video: String,
        status: String,
    ) = PublicationMetric(
        campaignKey = CampaignCalendar.key(platform, language, video),
        platform = platform,
        language = language,
        videoFile = video,
        status = status,
    )

    @Test
    fun `counts by status platform and language`() {
        val summary =
            CampaignAnalytics.aggregate(
                listOf(
                    metric("TIKTOK", "fr", "fr.mp4", "PUBLISHED"),
                    metric("TIKTOK", "en", "en.mp4", "DEGRADED"),
                    metric("YOUTUBE", "fr", "yt.mp4", "PUBLISHED"),
                ),
            )

        assertThat(summary.total).isEqualTo(3)
        assertThat(summary.published).isEqualTo(2)
        assertThat(summary.degraded).isEqualTo(1)
        assertThat(summary.failed).isZero()
        assertThat(summary.byPlatform).isEqualTo(mapOf("TIKTOK" to 2, "YOUTUBE" to 1))
        assertThat(summary.byLanguage).isEqualTo(mapOf("en" to 1, "fr" to 2))
    }

    @Test
    fun `publications are ordered deterministically`() {
        val summary =
            CampaignAnalytics.aggregate(
                listOf(
                    metric("YOUTUBE", "fr", "z.mp4", "PUBLISHED"),
                    metric("TIKTOK", "fr", "b.mp4", "PUBLISHED"),
                    metric("TIKTOK", "en", "a.mp4", "PUBLISHED"),
                ),
            )

        assertThat(summary.publications.map { it.campaignKey }).containsExactly(
            "TIKTOK|en|a.mp4",
            "TIKTOK|fr|b.mp4",
            "YOUTUBE|fr|z.mp4",
        )
    }

    @Test
    fun `an empty set is a valid zero report`() {
        val summary = CampaignAnalytics.aggregate(emptyList())

        assertThat(summary.total).isZero()
        assertThat(summary.publications).isEmpty()
    }
}

package runner.distribution

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate

class CampaignCalendarTest {
    private val monday = LocalDate.of(2026, 1, 5)

    private fun candidates(vararg files: String): List<CalendarCandidate> =
        files.mapIndexed { index, file ->
            CalendarCandidate(platform = "TIKTOK", language = "fr", videoFile = file)
        }

    @Test
    fun `three slots per week land on monday wednesday friday`() {
        val plan =
            CampaignCalendar.plan(
                candidates("a.mp4", "b.mp4", "c.mp4", "d.mp4", "e.mp4"),
                publishedKeys = emptySet(),
                start = monday,
                perWeek = 3,
            )

        assertThat(plan.slots.map { it.date }).containsExactly(
            LocalDate.of(2026, 1, 5),
            LocalDate.of(2026, 1, 7),
            LocalDate.of(2026, 1, 9),
            LocalDate.of(2026, 1, 12),
            LocalDate.of(2026, 1, 14),
        )
    }

    @Test
    fun `two slots per week use the first two weekdays`() {
        val plan =
            CampaignCalendar.plan(
                candidates("a.mp4", "b.mp4", "c.mp4"),
                publishedKeys = emptySet(),
                start = monday,
                perWeek = 2,
            )

        assertThat(plan.slots.map { it.date }).containsExactly(
            LocalDate.of(2026, 1, 5),
            LocalDate.of(2026, 1, 7),
            LocalDate.of(2026, 1, 12),
        )
    }

    @Test
    fun `deduplicates by platform language and video`() {
        val duplicate = CalendarCandidate(platform = "TIKTOK", language = "fr", videoFile = "a.mp4")
        val plan =
            CampaignCalendar.plan(
                listOf(duplicate, duplicate),
                publishedKeys = emptySet(),
                start = monday,
                perWeek = 3,
            )

        assertThat(plan.slots).hasSize(1)
    }

    @Test
    fun `skips already published keys deterministically`() {
        val all = candidates("a.mp4", "b.mp4", "c.mp4")
        val published = setOf(CampaignCalendar.key("TIKTOK", "fr", "b.mp4"))

        val plan = CampaignCalendar.plan(all, published, monday, perWeek = 3)

        assertThat(plan.slots.map { it.videoFile }).containsExactly("a.mp4", "c.mp4")
        assertThat(plan.skippedPublished).containsExactly(published.single())
    }

    @Test
    fun `perWeek outside 2-3 is rejected`() {
        assertThatThrownBy {
            CampaignCalendar.plan(candidates("a.mp4"), emptySet(), monday, perWeek = 4)
        }.isInstanceOf(IllegalArgumentException::class.java)
    }
}

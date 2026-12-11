package runner.distribution

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * GBL-002-2 — one `CampaignBundle` cell candidate (platform × language ×
 * video). The `CampaignBundle` manifest carries no campaign id, so the stable
 * dedupe/identity key is `platform|language|videoFile`.
 */
data class CalendarCandidate(
    val platform: String,
    val language: String,
    val videoFile: String,
) {
    val key: String get() = CampaignCalendar.key(platform, language, videoFile)
}

/** One planned publication slot (deterministic date). */
data class CalendarSlot(
    val key: String,
    val platform: String,
    val language: String,
    val videoFile: String,
    val date: LocalDate,
)

/** The deterministic editorial plan (2-3 capsules/week). */
data class CalendarPlan(
    val slots: List<CalendarSlot>,
    val skippedPublished: List<String>,
)

/**
 * GBL-002-2 — pure editorial calendar.
 *
 * Deterministic: candidates are deduplicated by [CalendarCandidate.key], sorted
 * by that key, and already-published keys are skipped (economy of ink — a bundle
 * is never re-planned once its publication report says `PUBLISHED`). Slots fall
 * on [DEFAULT_DAYS] (first [perWeek] weekdays), starting from the first allowed
 * date on or after [start].
 */
object CampaignCalendar {
    /** Mon/Wed/Fri — the 3 slots of a full week (first 2 for `perWeek=2`). */
    val DEFAULT_DAYS: List<DayOfWeek> =
        listOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)

    fun key(
        platform: String,
        language: String,
        videoFile: String,
    ): String = "${platform.trim().uppercase()}|${language.trim().lowercase()}|${videoFile.trim()}"

    fun plan(
        candidates: List<CalendarCandidate>,
        publishedKeys: Set<String>,
        start: LocalDate,
        perWeek: Int = 3,
    ): CalendarPlan {
        require(perWeek in 2..3) { "perWeek must be 2..3 (2-3 capsules/week), got $perWeek" }
        val days = DEFAULT_DAYS.take(perWeek)

        val deduped = LinkedHashMap<String, CalendarCandidate>()
        candidates.forEach { deduped.putIfAbsent(it.key, it) }

        val skipped = deduped.keys.filter { it in publishedKeys }.sorted()
        val pending = deduped.values.filter { it.key !in publishedKeys }.sortedBy { it.key }

        val slots = mutableListOf<CalendarSlot>()
        var weekStart = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        var index = 0
        while (index < pending.size) {
            for (day in days) {
                if (index >= pending.size) break
                val date = weekStart.with(TemporalAdjusters.nextOrSame(day))
                if (date.isBefore(start)) continue
                val candidate = pending[index]
                slots +=
                    CalendarSlot(
                        key = candidate.key,
                        platform = candidate.platform,
                        language = candidate.language,
                        videoFile = candidate.videoFile,
                        date = date,
                    )
                index++
            }
            weekStart = weekStart.plusWeeks(1)
        }
        return CalendarPlan(slots = slots, skippedPublished = skipped)
    }
}

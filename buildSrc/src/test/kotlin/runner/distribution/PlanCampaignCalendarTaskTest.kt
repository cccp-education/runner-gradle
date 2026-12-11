package runner.distribution

import org.assertj.core.api.Assertions.assertThat
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class PlanCampaignCalendarTaskTest {
    @TempDir
    lateinit var dir: Path

    private fun manifest(): Path {
        val file = dir.resolve("viral-campaign.json").toFile()
        file.writeText(
            """
            [
              { "language": "fr", "platform": "TIKTOK", "videoFile": "fr.mp4" },
              { "language": "en", "platform": "TIKTOK", "videoFile": "en.mp4" },
              { "language": "fr", "platform": "YOUTUBE", "videoFile": "yt.mp4" }
            ]
            """.trimIndent(),
        )
        return file.toPath()
    }

    private fun publishedReport(): Path {
        val file = dir.resolve("tiktok-publication.json").toFile()
        file.writeText(
            """
            { "platform": "TIKTOK", "language": "en", "videoFile": "en.mp4", "status": "PUBLISHED", "publishId": "p-1" }
            """.trimIndent(),
        )
        return file.toPath()
    }

    @Test
    fun `plans the pending cells and skips the published one`() {
        val project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build()
        val task = project.tasks.create("calendar", PlanCampaignCalendarTask::class.java).apply {
            manifestFile.set(manifest().toFile())
            publishedReports.from(publishedReport().toFile())
            start.set("2026-01-05")
            perWeek.set(2)
            outputFile.set(dir.resolve("out/campaign-calendar.json").toFile())
        }

        task.planCalendar()

        val report = dir.resolve("out/campaign-calendar.json").toFile().readText()
        assertThat(report).contains("\"start\" : \"2026-01-05\"")
        assertThat(report).contains("\"perWeek\" : 2")
        assertThat(report).contains("\"skippedPublished\" : [ \"TIKTOK|en|en.mp4\" ]")
        assertThat(report).contains("\"date\" : \"2026-01-05\"")
        assertThat(report).contains("\"date\" : \"2026-01-07\"")
    }

    @Test
    fun `a missing manifest yields an empty plan`() {
        val project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build()
        val task = project.tasks.create("calendar", PlanCampaignCalendarTask::class.java).apply {
            start.set("2026-01-05")
            perWeek.set(3)
            outputFile.set(dir.resolve("out/campaign-calendar.json").toFile())
        }

        task.planCalendar()

        val report = dir.resolve("out/campaign-calendar.json").toFile().readText()
        assertThat(report).contains("\"slots\" : [ ]")
    }
}

package runner.distribution

import org.assertj.core.api.Assertions.assertThat
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class AggregateCampaignAnalyticsTaskTest {
    @TempDir
    lateinit var dir: Path

    private fun report(
        name: String,
        content: String,
    ): Path = dir.resolve(name).toFile().apply { writeText(content.trimIndent()) }.toPath()

    @Test
    fun `aggregates the reports and ignores files without status`() {
        val tiktok =
            report(
                "tiktok-publication.json",
                """
                { "platform": "TIKTOK", "language": "fr", "videoFile": "fr.mp4", "status": "PUBLISHED", "publishId": "p-1" }
                """,
            )
        val batch =
            report(
                "batch.json",
                """
                [
                  { "platform": "TIKTOK", "language": "en", "videoFile": "en.mp4", "status": "DEGRADED", "reason": "no credentials" },
                  { "platform": "YOUTUBE", "language": "fr", "videoFile": "yt.mp4", "status": "PUBLISHED", "publishId": "yt-1" }
                ]
                """,
            )
        val calendar =
            report(
                "campaign-calendar.json",
                """
                { "start": "2026-01-05", "perWeek": 3, "slots": [], "skippedPublished": [] }
                """,
            )

        val project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build()
        val task = project.tasks.create("analytics", AggregateCampaignAnalyticsTask::class.java).apply {
            reportFiles.from(listOf(tiktok.toFile(), batch.toFile(), calendar.toFile()))
            outputFile.set(dir.resolve("out/campaign-analytics.json").toFile())
        }

        task.aggregateAnalytics()

        val report = dir.resolve("out/campaign-analytics.json").toFile().readText()
        assertThat(report).contains("\"total\" : 3")
        assertThat(report).contains("\"published\" : 2")
        assertThat(report).contains("\"degraded\" : 1")
        assertThat(report).contains("\"failed\" : 0")
        assertThat(report).contains("\"TIKTOK\" : 2")
        assertThat(report).contains("\"YOUTUBE\" : 1")
        assertThat(report).doesNotContain("campaign-calendar")
    }
}

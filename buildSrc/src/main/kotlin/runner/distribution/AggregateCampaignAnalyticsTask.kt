package runner.distribution

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

/**
 * GBL-002-3 — `aggregateCampaignAnalytics`: ingests the distribution reports
 * (read-only) and writes the aggregate exposed to ALGER / Brooklin Flow.
 *
 * D4: a dashboard never decides — the task only counts and orders, never writes
 * to a platform, never regenerates content. Files without a `status` (e.g. the
 * calendar) are ignored.
 */
@DisableCachingByDefault(because = "Orchestration: reads distribution reports")
abstract class AggregateCampaignAnalyticsTask : DefaultTask() {
    /** Publication reports (`tiktok-publication.json`, …). */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val reportFiles: ConfigurableFileCollection

    /** Read-only aggregate (`campaign-analytics.json`). */
    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun aggregateAnalytics() {
        val metrics = reportFiles.files.filter { it.isFile }.flatMap(::metricsOf)
        val summary = CampaignAnalytics.aggregate(metrics)
        writeSummary(summary)
        logger.lifecycle(
            "aggregateCampaignAnalytics: {} publication(s) — {} published, {} degraded, {} failed → {}",
            summary.total,
            summary.published,
            summary.degraded,
            summary.failed,
            outputFile.get().asFile.absolutePath,
        )
    }

    private fun metricsOf(file: File): List<PublicationMetric> {
        val root =
            try {
                MAPPER.readTree(file)
            } catch (e: Exception) {
                logger.warn("aggregateCampaignAnalytics: ignoring unreadable report {} — {}", file.name, e.message)
                return emptyList()
            }
        val nodes: List<JsonNode> = if (root.isArray) root.toList() else listOf(root)
        return nodes.mapNotNull { node ->
            val status = node.get("status")?.asText().orEmpty()
            if (status.isBlank()) return@mapNotNull null
            val platform = node.get("platform")?.asText().orEmpty()
            val language = node.get("language")?.asText().orEmpty()
            val video = node.get("videoFile")?.asText().orEmpty()
            if (platform.isBlank() || language.isBlank() || video.isBlank()) return@mapNotNull null
            PublicationMetric(
                campaignKey = CampaignCalendar.key(platform, language, video),
                platform = platform,
                language = language,
                videoFile = video,
                status = status.uppercase(),
                publishId = node.get("publishId")?.asText().orEmpty(),
            )
        }
    }

    private fun writeSummary(summary: CampaignAnalyticsSummary) {
        val root = MAPPER.createObjectNode()
        root.put("total", summary.total)
        root.put("published", summary.published)
        root.put("degraded", summary.degraded)
        root.put("failed", summary.failed)
        val byPlatform = root.putObject("byPlatform")
        summary.byPlatform.forEach { (platform, count) -> byPlatform.put(platform, count) }
        val byLanguage = root.putObject("byLanguage")
        summary.byLanguage.forEach { (language, count) -> byLanguage.put(language, count) }
        val publications = root.putArray("publications")
        summary.publications.forEach { metric ->
            val node = publications.addObject()
            node.put("campaignKey", metric.campaignKey)
            node.put("platform", metric.platform)
            node.put("language", metric.language)
            node.put("videoFile", metric.videoFile)
            node.put("status", metric.status)
            node.put("publishId", metric.publishId)
        }
        val out = outputFile.get().asFile.apply { parentFile?.mkdirs() }
        out.writeText(MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root))
    }

    private companion object {
        val MAPPER: ObjectMapper = ObjectMapper()
    }
}

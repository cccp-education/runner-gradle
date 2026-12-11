package runner.distribution

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.time.LocalDate

/**
 * GBL-002-2 — `planCampaignCalendar`: builds the deterministic editorial
 * calendar from the `CampaignBundle` manifest, skipping cells already published
 * (read from the distribution reports of GBL-002-1/GBL-002-3).
 *
 * Writes `build/distribution/campaign-calendar.json` (read-only input for the
 * pilot and the dashboards). No network, no content decision: the calendar
 * orders publications, it does not create them.
 */
@DisableCachingByDefault(because = "Orchestration: reads distribution reports")
abstract class PlanCampaignCalendarTask : DefaultTask() {
    /** `viral-campaign.json` produced by capsule (`CampaignBundle` array). */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val manifestFile: RegularFileProperty

    /** Publication reports (`tiktok-publication.json`, …) carrying published keys. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val publishedReports: ConfigurableFileCollection

    /** First day of the plan (ISO-8601). */
    @get:Input
    abstract val start: Property<String>

    /** Slots per week (2 or 3). */
    @get:Input
    abstract val perWeek: Property<Int>

    /** Planned calendar (read-only JSON). */
    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun planCalendar() {
        val manifest = manifestFile.orNull?.asFile
        val candidates =
            if (manifest != null && manifest.isFile) {
                try {
                    parseCandidates(manifest)
                } catch (e: Exception) {
                    logger.warn("planCampaignCalendar: invalid manifest {} — {}", manifest.name, e.message)
                    emptyList()
                }
            } else {
                emptyList()
            }
        val plan =
            CampaignCalendar.plan(
                candidates = candidates,
                publishedKeys = publishedKeys(publishedReports.files),
                start = LocalDate.parse(start.get()),
                perWeek = perWeek.get(),
            )
        writePlan(plan)
        logger.lifecycle(
            "planCampaignCalendar: {} slot(s) planned, {} already published → {}",
            plan.slots.size,
            plan.skippedPublished.size,
            outputFile.get().asFile.absolutePath,
        )
    }

    private fun parseCandidates(manifest: File): List<CalendarCandidate> {
        val root = MAPPER.readTree(manifest)
        require(root.isArray) { "viral-campaign.json must be a JSON array" }
        return root.mapNotNull { node ->
            val platform = node.get("platform")?.asText().orEmpty()
            val language = node.get("language")?.asText().orEmpty()
            val video = node.get("videoFile")?.asText().orEmpty()
            if (platform.isBlank() || language.isBlank() || video.isBlank()) {
                null
            } else {
                CalendarCandidate(platform = platform, language = language, videoFile = video)
            }
        }
    }

    private fun publishedKeys(files: Iterable<File>): Set<String> {
        val keys = mutableSetOf<String>()
        files.filter { it.isFile }.forEach { file ->
            val root =
                try {
                    MAPPER.readTree(file)
                } catch (e: Exception) {
                    logger.warn("planCampaignCalendar: ignoring unreadable report {} — {}", file.name, e.message)
                    return@forEach
                }
            val nodes: List<JsonNode> = if (root.isArray) root.toList() else listOf(root)
            nodes.forEach { node ->
                if (node.get("status")?.asText().equals("PUBLISHED", ignoreCase = true)) {
                    val platform = node.get("platform")?.asText().orEmpty()
                    val language = node.get("language")?.asText().orEmpty()
                    val video = node.get("videoFile")?.asText().orEmpty()
                    if (platform.isNotBlank() && language.isNotBlank() && video.isNotBlank()) {
                        keys += CampaignCalendar.key(platform, language, video)
                    }
                }
            }
        }
        return keys
    }

    private fun writePlan(plan: CalendarPlan) {
        val root = MAPPER.createObjectNode()
        root.put("start", start.get())
        root.put("perWeek", perWeek.get())
        val slots = root.putArray("slots")
        plan.slots.forEach { slot ->
            val node = slots.addObject()
            node.put("date", slot.date.toString())
            node.put("key", slot.key)
            node.put("platform", slot.platform)
            node.put("language", slot.language)
            node.put("videoFile", slot.videoFile)
        }
        val skipped = root.putArray("skippedPublished")
        plan.skippedPublished.forEach { skipped.add(it) }
        val out = outputFile.get().asFile.apply { parentFile?.mkdirs() }
        out.writeText(MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root))
    }

    private companion object {
        val MAPPER: ObjectMapper = ObjectMapper()
    }
}

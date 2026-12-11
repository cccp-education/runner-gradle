package runner.distribution

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import video.kernel.publish.HttpTransport
import java.io.File

/**
 * GBL-002-1 — `publishCampaignToTikTok`: distributes a `CampaignBundle` cell
 * (capsule CAP-VIRAL `viral-campaign.json`) to TikTok.
 *
 * N3 orchestration: the task reads the manifest, selects the `TIKTOK` bundle
 * for the requested language, and delegates the wire flow to the
 * [TikTokPublisher] over the N1 `video.kernel.publish.HttpTransport` seam.
 *
 * Degradation (AGENT.adoc, economy of ink): opt-in (`enabled=false` by default),
 * missing credentials or manifest → a warned `DEGRADED` report, never a failure
 * unless `strict=true`. YouTube upload remains frozen (D5) and is not involved.
 */
@DisableCachingByDefault(because = "External process-bound: publishes to TikTok over HTTP")
abstract class PublishCampaignToTikTokTask : DefaultTask() {
    /** `viral-campaign.json` produced by capsule (`CampaignBundle` array). */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val manifestFile: RegularFileProperty

    /**
     * Gitignored `tiktok.yaml` (access token, open id, privacy level).
     *
     * `@Internal`: a secret file is never a task input (no cache key, no log);
     * its absence is a normal degraded case, read lazily by the action.
     */
    @get:Internal
    abstract val credentialsFile: RegularFileProperty

    /** Target language of the bundle to publish. */
    @get:Input
    abstract val language: Property<String>

    /** Opt-in switch (`-PpublishTikTok=true`); disabled by default. */
    @get:Input
    abstract val publishEnabled: Property<Boolean>

    /** Promote a degraded/failed publication to a build failure. */
    @get:Input
    abstract val strict: Property<Boolean>

    /**
     * Dogfooding mock (`-PtiktokMock=true`) : use the in-memory
     * [MockHttpTransport] (no credentials, no network). Never the default; the
     * report is marked `mock=true` so analytics can distinguish it.
     */
    @get:Input
    abstract val mock: Property<Boolean>

    /** Read-only publication report (`tiktok-publication.json`). */
    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    /** Seam over HTTP — test-injectable. */
    @get:Internal
    var transport: HttpTransport = HttpClientTransport()

    init {
        mock.convention(false)
    }

    @TaskAction
    fun publishToTikTok() {
        if (!publishEnabled.get()) {
            logger.lifecycle("publishCampaignToTikTok: disabled (opt-in, -PpublishTikTok=true) — skipped")
            return
        }
        val manifest = manifestFile.orNull?.asFile
        if (manifest == null || !manifest.isFile) {
            degrade("no campaign manifest (set -PtiktokManifest)")
            return
        }
        val bundle =
            try {
                selectBundle(manifest.readText())
            } catch (e: Exception) {
                degrade("invalid campaign manifest ${manifest.name}: ${e.message}")
                return
            }
        if (bundle == null) {
            degrade("no TIKTOK bundle for language '${language.get()}' in ${manifest.name}")
            return
        }
        val video = resolveVideo(manifest, bundle.videoFile)
        if (!video.isFile) {
            degrade("video file not found: $video", bundle)
            return
        }
        val mockMode = mock.get()
        val credentials =
            TikTokCredentialsLoader.load(credentialsFile.orNull?.asFile)
                ?: if (mockMode) {
                    TikTokCredentials(accessToken = "mock")
                } else {
                    degrade("no TikTok credentials (gitignored tiktok.yaml)", bundle)
                    return
                }
        if (mockMode) {
            logger.lifecycle("publishCampaignToTikTok: MOCK transport — no network, report marked mock=true")
        }

        val publication =
            TikTokPublication(
                videoFile = video,
                title = bundle.title,
                caption = bundle.caption,
                hashtags = bundle.hashtags,
            )
        val effectiveTransport = if (mockMode) MockHttpTransport() else transport
        val result = TikTokPublisher(effectiveTransport).publish(publication, credentials)
        writeReport(bundle, result, mockMode)
        when (result) {
            is TikTokPublicationResult.Published ->
                logger.lifecycle(
                    "publishCampaignToTikTok: published {} ({}) → {}",
                    result.publishId,
                    result.status,
                    outputFile.get().asFile.absolutePath,
                )
            is TikTokPublicationResult.Degraded -> {
                logger.warn("publishCampaignToTikTok: degraded — {}", result.reason)
                if (strict.get()) throw GradleException(result.reason)
            }
            is TikTokPublicationResult.Failed -> {
                logger.error("publishCampaignToTikTok: failed — {}", result.reason)
                if (strict.get()) throw GradleException(result.reason)
            }
        }
    }

    private fun degrade(
        reason: String,
        bundle: Bundle? = null,
    ) {
        logger.warn("publishCampaignToTikTok: degraded — {}", reason)
        writeReport(bundle, TikTokPublicationResult.Degraded(reason), mock.get())
        if (strict.get()) throw GradleException(reason)
    }

    private fun selectBundle(json: String): Bundle? {
        val root = MAPPER.readTree(json)
        if (!root.isArray) return null
        val candidates = root.mapNotNull(::toBundle).filter { it.platform.equals("TIKTOK", ignoreCase = true) }
        return candidates.firstOrNull { it.language.equals(language.get(), ignoreCase = true) } ?: candidates.firstOrNull()
    }

    private fun toBundle(node: com.fasterxml.jackson.databind.JsonNode): Bundle? {
        val video = node.get("videoFile")?.asText().orEmpty()
        if (video.isBlank()) return null
        val metadata = node.get("metadata")
        return Bundle(
            language = node.get("language")?.asText().orEmpty(),
            platform = node.get("platform")?.asText().orEmpty(),
            videoFile = video,
            title =
                metadata?.get("title")?.asText()?.takeIf { it.isNotBlank() }
                    ?: metadata?.get("hook")?.asText().orEmpty(),
            caption = metadata?.get("caption")?.asText().orEmpty(),
            hashtags = metadata?.get("hashtags")?.map { it.asText() } ?: emptyList(),
        )
    }

    private fun resolveVideo(
        manifest: File,
        path: String,
    ): File {
        val file = File(path)
        return if (file.isAbsolute) file else manifest.parentFile.resolve(path)
    }

    private fun writeReport(
        bundle: Bundle?,
        result: TikTokPublicationResult,
        mock: Boolean,
    ) {
        val node: ObjectNode = MAPPER.createObjectNode()
        node.put("platform", "TIKTOK")
        node.put("mock", mock)
        bundle?.let {
            node.put("language", it.language)
            node.put("videoFile", it.videoFile)
        }
        when (result) {
            is TikTokPublicationResult.Published -> {
                node.put("status", "PUBLISHED")
                node.put("publishId", result.publishId)
                node.put("remoteStatus", result.status)
            }
            is TikTokPublicationResult.Degraded -> {
                node.put("status", "DEGRADED")
                node.put("reason", result.reason)
            }
            is TikTokPublicationResult.Failed -> {
                node.put("status", "FAILED")
                node.put("reason", result.reason)
            }
        }
        val out = outputFile.get().asFile.apply { parentFile?.mkdirs() }
        out.writeText(MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(node))
    }

    private data class Bundle(
        val language: String,
        val platform: String,
        val videoFile: String,
        val title: String,
        val caption: String,
        val hashtags: List<String>,
    )

    private companion object {
        val MAPPER: ObjectMapper = ObjectMapper()
    }
}

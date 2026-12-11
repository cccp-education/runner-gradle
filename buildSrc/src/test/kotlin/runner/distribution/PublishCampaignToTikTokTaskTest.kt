package runner.distribution

import org.assertj.core.api.Assertions.assertThat
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import video.kernel.publish.HttpTransport
import video.kernel.publish.PublishHttpRequest
import video.kernel.publish.PublishHttpResponse
import java.nio.file.Path

class PublishCampaignToTikTokTaskTest {
    @TempDir
    lateinit var dir: Path

    private class FakeTransport(
        private val handler: (PublishHttpRequest) -> PublishHttpResponse,
    ) : HttpTransport {
        val requests = mutableListOf<PublishHttpRequest>()

        override fun send(request: PublishHttpRequest): PublishHttpResponse {
            requests += request
            return handler(request)
        }
    }

    private fun manifest(): Path {
        dir.resolve("clip.mp4").toFile().writeBytes(ByteArray(16) { it.toByte() })
        return dir.resolve("viral-campaign.json").toFile().apply {
            writeText(
                """
                [
                  {
                    "language": "fr",
                    "platform": "TIKTOK",
                    "videoFile": "clip.mp4",
                    "thumbnailFile": "",
                    "subtitleFile": "",
                    "metadata": { "hook": "Hook", "title": "Titre", "caption": "Caption", "hashtags": ["#content"] }
                  }
                ]
                """.trimIndent(),
            )
        }.toPath()
    }

    private fun credentials(): Path =
        dir.resolve("tiktok.yaml").toFile().apply { writeText("access_token: token-123\n") }.toPath()

    private fun task(
        manifest: Path,
        credentials: Path?,
    ): PublishCampaignToTikTokTask {
        val project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build()
        return project.tasks.create("tiktok", PublishCampaignToTikTokTask::class.java).apply {
            publishEnabled.set(true)
            strict.set(false)
            language.set("fr")
            manifestFile.set(manifest.toFile())
            credentials?.let { credentialsFile.set(it.toFile()) }
            outputFile.set(dir.resolve("out/tiktok-publication.json").toFile())
        }
    }

    @Test
    fun `publishes the TIKTOK bundle through the fake transport`() {
        val task = task(manifest(), credentials())
        task.transport =
            FakeTransport { request ->
                when (request.url) {
                    TikTokPublishCommand.INIT_URL ->
                        PublishHttpResponse(200, """{"data":{"publish_id":"p-9","upload_url":"https://upload/9"}}""")
                    "https://upload/9" -> PublishHttpResponse(201, "")
                    else -> PublishHttpResponse(200, """{"data":{"status":"PUBLISH_COMPLETE"}}""")
                }
            }

        task.publishToTikTok()

        val report = dir.resolve("out/tiktok-publication.json").toFile().readText()
        assertThat(report).contains("\"status\" : \"PUBLISHED\"")
        assertThat(report).contains("\"publishId\" : \"p-9\"")
        assertThat(report).contains("\"videoFile\" : \"clip.mp4\"")
    }

    @Test
    fun `without credentials the report is DEGRADED and the build does not fail`() {
        val task = task(manifest(), credentials = null)
        task.transport = FakeTransport { error("must not be called") }

        task.publishToTikTok()

        val report = dir.resolve("out/tiktok-publication.json").toFile().readText()
        assertThat(report).contains("\"status\" : \"DEGRADED\"")
        assertThat(report).contains("tiktok.yaml")
    }

    @Test
    fun `disabled is a no-op`() {
        val task = task(manifest(), credentials())
        task.publishEnabled.set(false)

        task.publishToTikTok()

        assertThat(dir.resolve("out/tiktok-publication.json")).doesNotExist()
    }

    @Test
    fun `mock mode publishes without credentials and marks the report`() {
        val task = task(manifest(), credentials = null)
        task.mock.set(true)

        task.publishToTikTok()

        val report = dir.resolve("out/tiktok-publication.json").toFile().readText()
        assertThat(report).contains("\"status\" : \"PUBLISHED\"")
        assertThat(report).contains("\"mock\" : true")
        assertThat(report).contains("\"publishId\" : \"mock-1\"")
    }
}

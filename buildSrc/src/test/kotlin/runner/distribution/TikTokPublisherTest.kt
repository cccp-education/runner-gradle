package runner.distribution

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import video.kernel.publish.HttpTransport
import video.kernel.publish.PublishHttpRequest
import video.kernel.publish.PublishHttpResponse
import java.nio.file.Path

class TikTokPublisherTest {
    @TempDir
    lateinit var dir: Path

    private val credentials = TikTokCredentials(accessToken = "token-123")

    private fun publication(): TikTokPublication {
        val file = dir.resolve("clip.mp4").toFile()
        file.writeBytes(ByteArray(16) { it.toByte() })
        return TikTokPublication(videoFile = file, title = "Campaign")
    }

    private class FakeTransport(
        private val handler: (PublishHttpRequest) -> PublishHttpResponse,
    ) : HttpTransport {
        val requests = mutableListOf<PublishHttpRequest>()

        override fun send(request: PublishHttpRequest): PublishHttpResponse {
            requests += request
            return handler(request)
        }
    }

    @Test
    fun `a full flow returns Published across the N1 seam`() {
        val transport =
            FakeTransport { request ->
                when (request.url) {
                    TikTokPublishCommand.INIT_URL ->
                        PublishHttpResponse(200, """{"data":{"publish_id":"p-1","upload_url":"https://upload/1"}}""")
                    "https://upload/1" -> PublishHttpResponse(201, "")
                    TikTokPublishCommand.STATUS_URL -> PublishHttpResponse(200, """{"data":{"status":"PUBLISH_COMPLETE"}}""")
                    else -> PublishHttpResponse(404, "unexpected ${request.url}")
                }
            }

        val result = TikTokPublisher(transport).publish(publication(), credentials)

        assertThat(result).isEqualTo(TikTokPublicationResult.Published("p-1", "PUBLISH_COMPLETE"))
        assertThat(transport.requests).hasSize(3)
        assertThat(transport.requests.first().url).isEqualTo(TikTokPublishCommand.INIT_URL)
    }

    @Test
    fun `missing credentials degrade without touching the network`() {
        val transport = FakeTransport { error("must not be called") }

        val result = TikTokPublisher(transport).publish(publication(), TikTokCredentials(accessToken = ""))

        assertThat(result).isInstanceOf(TikTokPublicationResult.Degraded::class.java)
        assertThat(transport.requests).isEmpty()
    }

    @Test
    fun `an init refusal is Failed`() {
        val transport = FakeTransport { PublishHttpResponse(400, """{"error":"invalid_params"}""") }

        val result = TikTokPublisher(transport).publish(publication(), credentials)

        assertThat(result).isInstanceOf(TikTokPublicationResult.Failed::class.java)
        assertThat((result as TikTokPublicationResult.Failed).reason).contains("init HTTP 400")
    }

    @Test
    fun `a FAILED remote status is Failed`() {
        val transport =
            FakeTransport { request ->
                when (request.url) {
                    TikTokPublishCommand.INIT_URL ->
                        PublishHttpResponse(200, """{"data":{"publish_id":"p-1","upload_url":"https://upload/1"}}""")
                    "https://upload/1" -> PublishHttpResponse(201, "")
                    else -> PublishHttpResponse(200, """{"data":{"status":"FAILED"}}""")
                }
            }

        val result = TikTokPublisher(transport).publish(publication(), credentials)

        assertThat(result).isInstanceOf(TikTokPublicationResult.Failed::class.java)
    }

    @Test
    fun `a network exception is Failed, never thrown`() {
        val transport = FakeTransport { throw java.io.IOException("boom") }

        val result = TikTokPublisher(transport).publish(publication(), credentials)

        assertThat(result).isInstanceOf(TikTokPublicationResult.Failed::class.java)
        assertThat((result as TikTokPublicationResult.Failed).reason).contains("network")
    }
}

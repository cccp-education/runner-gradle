package runner.distribution

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import video.kernel.publish.PublishHttpResponse
import java.nio.file.Path

class TikTokPublishCommandTest {
    @TempDir
    lateinit var dir: Path

    private val credentials = TikTokCredentials(accessToken = "token-123", openId = "open-1", privacyLevel = "SELF_ONLY")

    private fun video(bytes: Int = 12): TikTokPublication {
        val file = dir.resolve("clip.mp4").toFile()
        file.writeBytes(ByteArray(bytes) { it.toByte() })
        return TikTokPublication(videoFile = file, title = "Hook \"quoted\"", caption = "caption", hashtags = listOf("#content"))
    }

    @Test
    fun `init request carries the metadata and the file source info`() {
        val request = TikTokPublishCommand.initRequest(video(), credentials)

        assertThat(request.method).isEqualTo("POST")
        assertThat(request.url).isEqualTo(TikTokPublishCommand.INIT_URL)
        assertThat(request.headers["Authorization"]).isEqualTo("Bearer token-123")
        val body = request.body.toString(Charsets.UTF_8)
        assertThat(body).contains("\"title\":\"Hook \\\"quoted\\\"\"")
        assertThat(body).contains("\"privacy_level\":\"SELF_ONLY\"")
        assertThat(body).contains("\"source\":\"FILE_UPLOAD\"")
        assertThat(body).contains("\"video_size\":12")
        assertThat(body).contains("\"total_chunk_count\":1")
    }

    @Test
    fun `init response exposes the publish id and upload url`() {
        val init =
            TikTokPublishCommand.parseInit(
                PublishHttpResponse(
                    statusCode = 200,
                    body = """{"data":{"publish_id":"p-1","upload_url":"https://upload.example/1"}}""",
                ),
            )

        assertThat(init).isNotNull
        assertThat(init!!.publishId).isEqualTo("p-1")
        assertThat(init.uploadUrl).isEqualTo("https://upload.example/1")
    }

    @Test
    fun `upload request carries the byte range and the exact chunk`() {
        val publication = video(bytes = 12)
        val request = TikTokPublishCommand.uploadRequest("https://upload.example/1", publication, chunk = 12, index = 0)

        assertThat(request.method).isEqualTo("PUT")
        assertThat(request.headers["Content-Range"]).isEqualTo("bytes 0-11/12")
        assertThat(request.body).isEqualTo(publication.videoFile.readBytes())
    }

    @Test
    fun `status request and parser`() {
        val request = TikTokPublishCommand.statusRequest("p-1", credentials)
        assertThat(request.url).isEqualTo(TikTokPublishCommand.STATUS_URL)
        assertThat(request.body.toString(Charsets.UTF_8)).contains("\"publish_id\":\"p-1\"")

        assertThat(
            TikTokPublishCommand.parseStatus("""{"data":{"status":"PUBLISH_COMPLETE"}}"""),
        ).isEqualTo("PUBLISH_COMPLETE")
    }

    @Test
    fun `a file above 5 MB keeps a single chunk`() {
        assertThat(TikTokPublishCommand.chunkSize(4_000_000)).isEqualTo(4_000_000)
        assertThat(TikTokPublishCommand.chunkSize(80_000_000)).isEqualTo(TikTokPublishCommand.MAX_CHUNK)
    }

    @Test
    fun `missing access token is not publishable`() {
        assertThat(TikTokCredentials(accessToken = "").missingFields()).containsExactly("access_token")
        assertThat(TikTokCredentials(accessToken = "").canPublish()).isFalse()
    }
}

package runner.distribution

import video.kernel.publish.HttpTransport
import video.kernel.publish.PublishHttpRequest
import video.kernel.publish.PublishHttpResponse
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * GBL-002-1 — N3 adapter of the shared `video.kernel.publish.HttpTransport`
 * seam: the JDK `HttpClient` is the only network implementation, so unit tests
 * inject a fake and never touch the network.
 */
class HttpClientTransport(
    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build(),
) : HttpTransport {
    override fun send(request: PublishHttpRequest): PublishHttpResponse {
        val builder = HttpRequest.newBuilder(URI.create(request.url)).timeout(Duration.ofSeconds(120))
        request.headers.forEach { (key, value) -> builder.header(key, value) }
        val body =
            if (request.body.isEmpty()) {
                HttpRequest.BodyPublishers.noBody()
            } else {
                HttpRequest.BodyPublishers.ofByteArray(request.body)
            }
        builder.method(request.method, body)
        val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        return PublishHttpResponse(
            statusCode = response.statusCode(),
            body = response.body(),
            headers = response.headers().map().mapValues { (_, values) -> values.joinToString(",") },
        )
    }
}

/**
 * GBL-002-1 — publishes one `CampaignBundle` cell to TikTok across the N1 seam.
 *
 * The publisher **never throws**: missing credentials → [TikTokPublicationResult.Degraded],
 * a refused/failed attempt → [TikTokPublicationResult.Failed]. Reuses the pure
 * [TikTokPublishCommand] builders/parsers; no SDK, no Jackson in the wire path.
 */
class TikTokPublisher(
    private val transport: HttpTransport = HttpClientTransport(),
) {
    fun publish(
        publication: TikTokPublication,
        credentials: TikTokCredentials,
    ): TikTokPublicationResult {
        val missing = credentials.missingFields()
        if (missing.isNotEmpty()) {
            return TikTokPublicationResult.Degraded("TikTok credentials missing: ${missing.joinToString(", ")}")
        }
        return try {
            val init = transport.send(TikTokPublishCommand.initRequest(publication, credentials))
            if (init.statusCode !in 200..299) {
                return TikTokPublicationResult.Failed("init HTTP ${init.statusCode}: ${init.body.take(200)}")
            }
            val parsed =
                TikTokPublishCommand.parseInit(init)
                    ?: return TikTokPublicationResult.Failed("no publish_id/upload_url in init response")

            val size = publication.videoFile.length()
            val chunk = TikTokPublishCommand.chunkSize(size.coerceAtLeast(1L))
            val totalChunks = ((size + chunk - 1) / chunk).coerceAtLeast(1L)
            for (index in 0 until totalChunks.toInt()) {
                val upload = transport.send(TikTokPublishCommand.uploadRequest(parsed.uploadUrl, publication, chunk, index))
                if (upload.statusCode !in 200..299 && upload.statusCode != 206) {
                    return TikTokPublicationResult.Failed("upload chunk $index HTTP ${upload.statusCode}: ${upload.body.take(200)}")
                }
            }

            val status = transport.send(TikTokPublishCommand.statusRequest(parsed.publishId, credentials))
            val state = TikTokPublishCommand.parseStatus(status.body) ?: "PROCESSING_UPLOAD"
            if (state == "FAILED") {
                TikTokPublicationResult.Failed("TikTok refused the publication (status FAILED)")
            } else {
                TikTokPublicationResult.Published(parsed.publishId, state)
            }
        } catch (e: Exception) {
            TikTokPublicationResult.Failed("TikTok network error: ${e.message ?: e::class.simpleName}")
        }
    }
}

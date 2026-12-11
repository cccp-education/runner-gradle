package runner.distribution

import video.kernel.publish.HttpTransport
import video.kernel.publish.PublishHttpRequest
import video.kernel.publish.PublishHttpResponse

/**
 * GBL-002-4 (mock) — deterministic in-memory TikTok transport.
 *
 * The pilot has no TikTok credentials yet, so the funnel is dogfooded with a
 * scripted transport that simulates init / chunk upload / status fetch without
 * touching the network. It is **never** the default: the task exposes it only
 * behind `-PtiktokMock=true`, and the publication report is marked `mock=true`.
 */
class MockHttpTransport(
    private val publishIdPrefix: String = "mock",
    private val remoteStatus: String = "PUBLISH_COMPLETE",
) : HttpTransport {
    val requests: MutableList<PublishHttpRequest> = mutableListOf()
    private var sequence: Int = 0

    override fun send(request: PublishHttpRequest): PublishHttpResponse {
        requests += request
        return when {
            request.url == TikTokPublishCommand.INIT_URL -> {
                sequence++
                val id = "$publishIdPrefix-$sequence"
                PublishHttpResponse(200, """{"data":{"publish_id":"$id","upload_url":"mock://upload/$id"}}""")
            }
            request.url.startsWith("mock://upload/") -> PublishHttpResponse(201, "")
            request.url == TikTokPublishCommand.STATUS_URL ->
                PublishHttpResponse(200, """{"data":{"status":"$remoteStatus"}}""")
            else -> PublishHttpResponse(404, "unexpected ${request.url}")
        }
    }
}

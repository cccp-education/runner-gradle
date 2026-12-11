package runner.distribution

import video.kernel.publish.PublishHttpRequest
import video.kernel.publish.PublishHttpResponse
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * GBL-002-1 — pure builders/parsers for the TikTok Content Posting API v2
 * (direct post, file upload), mirroring the N1 `YouTubePublishCommand` pattern:
 * no I/O, no JSON library, no SDK. The N3 adapter only sequences these
 * functions through `video.kernel.publish.HttpTransport`.
 *
 * Flow:
 * 1. `POST /v2/post/publish/video/init/` → `publish_id` + `upload_url`;
 * 2. `PUT <upload_url>` the video chunks (`Content-Range`);
 * 3. `POST /v2/post/publish/status/fetch/` → the publication status.
 */
object TikTokPublishCommand {
    const val INIT_URL: String = "https://open.tiktokapis.com/v2/post/publish/video/init/"
    const val STATUS_URL: String = "https://open.tiktokapis.com/v2/post/publish/status/fetch/"

    /** TikTok requires a chunk size between 5 MB and 64 MB (last chunk excepted). */
    const val MIN_CHUNK: Long = 5_000_000L
    const val MAX_CHUNK: Long = 64_000_000L

    data class Init(
        val publishId: String,
        val uploadUrl: String,
    )

    /** The init request (metadata + source info) for [publication]. */
    fun initRequest(
        publication: TikTokPublication,
        credentials: TikTokCredentials,
    ): PublishHttpRequest {
        val size = publication.videoFile.length().coerceAtLeast(1L)
        val chunk = chunkSize(size)
        val totalChunks = ((size + chunk - 1) / chunk).coerceAtLeast(1L)
        val title = publication.title.ifBlank { "Campaign" }.take(2200)
        val postInfo =
            buildString {
                append("{\"title\":").append(jsonString(title))
                append(",\"privacy_level\":").append(jsonString(credentials.privacyLevel))
                append(",\"disable_comment\":false,\"disable_duet\":false,\"disable_stitch\":false}")
            }
        val sourceInfo =
            buildString {
                append("{\"source\":\"FILE_UPLOAD\",\"video_size\":").append(size)
                append(",\"chunk_size\":").append(chunk)
                append(",\"total_chunk_count\":").append(totalChunks).append('}')
            }
        val body = "{\"post_info\":$postInfo,\"source_info\":$sourceInfo}"
        return PublishHttpRequest(
            method = "POST",
            url = INIT_URL,
            headers = jsonHeaders(credentials),
            body = body.toByteArray(StandardCharsets.UTF_8),
        )
    }

    /** Extracts `publish_id` and `upload_url` from the init response. */
    fun parseInit(response: PublishHttpResponse): Init? {
        val publishId = field(response.body, "publish_id") ?: return null
        val uploadUrl = field(response.body, "upload_url") ?: response.headers["location"] ?: return null
        return Init(publishId, uploadUrl)
    }

    /** One `PUT` of the 0-based [index] chunk of [publication]. */
    fun uploadRequest(
        uploadUrl: String,
        publication: TikTokPublication,
        chunk: Long,
        index: Int,
    ): PublishHttpRequest {
        val size = publication.videoFile.length()
        val start = index * chunk
        val end = minOf(start + chunk, size) - 1
        val length = (end - start + 1).toInt()
        return PublishHttpRequest(
            method = "PUT",
            url = uploadUrl,
            headers =
                mapOf(
                    "Content-Type" to "video/mp4",
                    "Content-Range" to "bytes $start-$end/$size",
                ),
            body = readChunk(publication.videoFile, start, length),
        )
    }

    /** The status-fetch request for [publishId]. */
    fun statusRequest(
        publishId: String,
        credentials: TikTokCredentials,
    ): PublishHttpRequest =
        PublishHttpRequest(
            method = "POST",
            url = STATUS_URL,
            headers = jsonHeaders(credentials),
            body = """{"publish_id":${jsonString(publishId)}}""".toByteArray(StandardCharsets.UTF_8),
        )

    /** Extracts the `status` field (`PUBLISH_COMPLETE`, `FAILED`, …). */
    fun parseStatus(body: String): String? = field(body, "status")

    /** A single-chunk upload for files up to [MIN_CHUNK], 64 MB chunks above. */
    fun chunkSize(size: Long): Long =
        when {
            size <= MIN_CHUNK -> size.coerceAtLeast(1L)
            size >= MAX_CHUNK -> MAX_CHUNK
            else -> size
        }

    private fun jsonHeaders(credentials: TikTokCredentials): Map<String, String> =
        mapOf(
            "Authorization" to "Bearer ${credentials.accessToken}",
            "Content-Type" to "application/json; charset=UTF-8",
        )

    private fun field(
        json: String,
        name: String,
    ): String? = Regex(""""${Regex.escape(name)}"\s*:\s*"([^"]*)"""").find(json)?.groupValues?.get(1)

    private fun jsonString(value: String): String =
        buildString {
            append('"')
            value.forEach { ch ->
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
            append('"')
        }

    private fun readChunk(
        file: File,
        start: Long,
        length: Int,
    ): ByteArray =
        file.inputStream().use { input ->
            input.skipNBytes(start)
            val buffer = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(buffer, read, length - read)
                if (n < 0) break
                read += n
            }
            if (read == length) buffer else buffer.copyOf(read)
        }
}

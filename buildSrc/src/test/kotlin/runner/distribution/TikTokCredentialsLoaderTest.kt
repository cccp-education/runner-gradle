package runner.distribution

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class TikTokCredentialsLoaderTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `loads access token, open id and privacy level from tiktok yaml`() {
        val file =
            dir.resolve("tiktok.yaml").toFile().apply {
                writeText(
                    """
                    # gitignored secret file
                    access_token: "secret-token"
                    open_id: open-42
                    privacy_level: SELF_ONLY
                    """.trimIndent(),
                )
            }

        val credentials = TikTokCredentialsLoader.load(file)

        assertThat(credentials).isNotNull
        assertThat(credentials!!.accessToken).isEqualTo("secret-token")
        assertThat(credentials.openId).isEqualTo("open-42")
        assertThat(credentials.privacyLevel).isEqualTo("SELF_ONLY")
        assertThat(credentials.canPublish()).isTrue()
    }

    @Test
    fun `toString never prints the access token`() {
        val credentials = TikTokCredentials(accessToken = "super-secret")

        assertThat(credentials.toString()).doesNotContain("super-secret")
        assertThat(credentials.toString()).contains("accessToken=***")
    }

    @Test
    fun `a missing file yields null`() {
        assertThat(TikTokCredentialsLoader.load(dir.resolve("absent.yaml").toFile())).isNull()
        assertThat(TikTokCredentialsLoader.load(null)).isNull()
    }

    @Test
    fun `a file without an access token yields null`() {
        val file = dir.resolve("tiktok.yaml").toFile().apply { writeText("open_id: open-1\n") }

        assertThat(TikTokCredentialsLoader.load(file)).isNull()
    }
}

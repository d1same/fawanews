package sc.fawanews.app.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import sc.fawanews.app.data.FawaRepository
import java.io.File
import java.util.concurrent.TimeUnit

class GithubAppUpdate(
    private val client: OkHttpClient = updateClient(),
) {
    suspend fun latestNewerThan(localVersion: String): AppRelease? =
        when (val result = checkForUpdate(localVersion)) {
            is UpdateCheckResult.Available -> result.release
            else -> null
        }

    suspend fun checkForUpdate(localVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        runCatching {
            val release = fetchLatestViaApi() ?: fetchLatestViaRedirect()
                ?: return@runCatching UpdateCheckResult.Error("Could not reach update server")
            if (isNewerVersion(release.versionName, localVersion)) {
                UpdateCheckResult.Available(release)
            } else {
                UpdateCheckResult.UpToDate
            }
        }.getOrElse { error ->
            UpdateCheckResult.Error(error.message ?: "Update check failed")
        }
    }

    suspend fun download(
        release: AppRelease,
        cacheDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        val folder = File(cacheDir, "updates").apply { mkdirs() }
        // Clean out older cached APKs so updates do not accumulate in app cache.
        folder.listFiles()?.forEach { existing ->
            if (existing.name != release.apkName) {
                existing.delete()
            }
        }
        val dest = File(folder, release.apkName)
        val tmp = File(folder, "${release.apkName}.part")
        if (tmp.exists()) tmp.delete()

        val request = Request.Builder()
            .url(release.apkUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/vnd.android.package-archive")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("HTTP ${response.code}")
                }
                val body = response.body ?: error("Empty update download")
                val expectedLength = body.contentLength().takeIf { it > 0L }
                    ?: release.apkSizeBytes
                    ?: -1L
                val buffer = ByteArray(16 * 1024)
                var downloaded = 0L
                val magic = ByteArray(4)
                var magicRead = 0

                tmp.outputStream().use { output ->
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (magicRead < 4) {
                                val take = minOf(read, 4 - magicRead)
                                System.arraycopy(buffer, 0, magic, magicRead, take)
                                magicRead += take
                            }
                            output.write(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, expectedLength)
                        }
                    }
                }
                if (downloaded <= 0L || !hasValidApkMagic(magic)) {
                    error("Downloaded update file is invalid")
                }
                if (expectedLength > 0L && downloaded != expectedLength) {
                    error("Incomplete download ($downloaded / $expectedLength bytes)")
                }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            dest
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    private fun fetchLatestViaApi(): AppRelease? {
        val request = Request.Builder()
            .url(LATEST_API_URL)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/vnd.github+json")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                val parsed = json.decodeFromString<GithubReleaseJson>(body)
                selectReleaseApk(
                    tagName = parsed.tagName,
                    assets = parsed.assets.map {
                        ReleaseAsset(it.name, it.browserDownloadUrl, it.size)
                    },
                    releaseNotes = parsed.body,
                )
            }
        }.getOrNull()
    }

    /** Fallback when unauthenticated GitHub API hits its 60 req/hr IP limit (common on VPNs). */
    private fun fetchLatestViaRedirect(): AppRelease? {
        val request = Request.Builder()
            .url(LATEST_WEB_URL)
            .header("User-Agent", USER_AGENT)
            .build()
        return runCatching {
            val candidate = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                releaseFromRedirectUrl(response.request.url.toString())
            } ?: return null
            val head = Request.Builder()
                .url(candidate.apkUrl)
                .head()
                .header("User-Agent", USER_AGENT)
                .build()
            client.newCall(head).execute().use { headResp ->
                if (!headResp.isSuccessful) return null
                val size = headResp.header("Content-Length")?.toLongOrNull()
                candidate.copy(apkSizeBytes = size)
            }
        }.getOrNull()
    }

    @Serializable
    private data class GithubReleaseJson(
        @SerialName("tag_name") val tagName: String,
        val body: String? = null,
        val assets: List<GithubAssetJson> = emptyList(),
    )

    @Serializable
    private data class GithubAssetJson(
        val name: String,
        @SerialName("browser_download_url") val browserDownloadUrl: String,
        val size: Long? = null,
    )

    companion object {
        private const val LATEST_API_URL =
            "https://api.github.com/repos/d1same/fawanews/releases/latest"
        private const val LATEST_WEB_URL =
            "https://github.com/d1same/fawanews/releases/latest"
        private const val USER_AGENT = "Clutch-Android"

        private val json = Json { ignoreUnknownKeys = true }

        private fun updateClient(): OkHttpClient =
            FawaRepository.defaultClient().newBuilder()
                .readTimeout(2, TimeUnit.MINUTES)
                .build()
    }
}

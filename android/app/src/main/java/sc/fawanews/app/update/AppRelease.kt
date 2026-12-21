package sc.fawanews.app.update

data class AppRelease(
    val versionName: String,
    val apkUrl: String,
    val apkName: String,
    val releaseNotes: String? = null,
    val apkSizeBytes: Long? = null,
)

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long? = null,
)

sealed interface UpdateCheckResult {
    data class Available(val release: AppRelease) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

fun isNewerVersion(remote: String, local: String): Boolean {
    val remoteParts = versionParts(remote)
    val localParts = versionParts(local)
    val count = maxOf(remoteParts.size, localParts.size)
    for (index in 0 until count) {
        val remotePart = remoteParts.getOrElse(index) { 0 }
        val localPart = localParts.getOrElse(index) { 0 }
        if (remotePart != localPart) return remotePart > localPart
    }
    return false
}

fun selectReleaseApk(
    tagName: String,
    assets: List<ReleaseAsset>,
    releaseNotes: String? = null,
): AppRelease? {
    val apks = assets.filter { asset ->
        asset.name.endsWith(".apk", ignoreCase = true) &&
            !asset.name.contains("debug", ignoreCase = true)
    }
    val chosen = apks.firstOrNull { it.name.startsWith("Clutch", ignoreCase = true) }
        ?: apks.firstOrNull { it.name.startsWith("FawaNews", ignoreCase = true) }
        ?: apks.firstOrNull()
        ?: return null
    val versionName = tagName.trim().removePrefix("v").removePrefix("V")
    if (versionName.isBlank()) return null
    return AppRelease(
        versionName = versionName,
        apkUrl = chosen.downloadUrl,
        apkName = chosen.name,
        releaseNotes = releaseNotes?.trim()?.takeIf { it.isNotBlank() },
        apkSizeBytes = chosen.sizeBytes?.takeIf { it > 0L },
    )
}

/**
 * Fallback parser when GitHub's JSON API is rate-limited: builds the expected APK URL
 * from the redirected `/releases/tag/vX.Y.Z` web URL.
 */
fun releaseFromRedirectUrl(finalUrl: String, repoSlug: String = "d1same/fawanews"): AppRelease? {
    val marker = "/releases/tag/"
    val index = finalUrl.indexOf(marker)
    if (index < 0) return null
    val tag = finalUrl.substring(index + marker.length)
        .substringBefore('?')
        .substringBefore('#')
        .trim('/')
    val versionName = tag.removePrefix("v").removePrefix("V")
    if (versionName.isBlank()) return null
    val apkName = "Clutch-$versionName.apk"
    return AppRelease(
        versionName = versionName,
        apkUrl = "https://github.com/$repoSlug/releases/download/$tag/$apkName",
        apkName = apkName,
    )
}

/** APK files are standard ZIP archives starting with the PK\x03\x04 local file header. */
fun hasValidApkMagic(header: ByteArray): Boolean =
    header.size >= 4 &&
        header[0] == 0x50.toByte() &&
        header[1] == 0x4B.toByte() &&
        header[2] == 0x03.toByte() &&
        header[3] == 0x04.toByte()

private fun versionParts(version: String): List<Int> =
    version.trim()
        .removePrefix("v")
        .removePrefix("V")
        .split('.')
        .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

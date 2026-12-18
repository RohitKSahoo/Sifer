package com.rohit.sifer.logic

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.rohit.sifer.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val hasUpdate: Boolean,
    val latestVersion: String,
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val downloadUrl: String?,
    val releaseNotes: String = "",
    val releasePageUrl: String = "https://github.com/RohitKSahoo/Sifer/releases",
    val assetSizeBytes: Long = 0L,
    val sha256Expected: String? = null,
    val isError: Boolean = false
)

internal data class SelectedApkAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256Expected: String?
)

class UpdateManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val OWNER = "RohitKSahoo"
        private const val REPO = "Sifer"
        private const val GITHUB_API_URL = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
        private const val RELEASES_PAGE_URL = "https://github.com/$OWNER/$REPO/releases"
        private const val PREFS_NAME = "updater_prefs"
        private const val KEY_ETAG = "etag"
        private const val KEY_CACHED_JSON = "cached_json"
        private const val KEY_LAST_CHECKED_AT = "last_checked_at"
        private const val KEY_SKIPPED_VERSION = "skipped_version"
        private const val KEY_NOTIFIED_VERSION = "notified_version"

        private const val COOLDOWN_MS = 6L * 60L * 60L * 1000L // 6 hours
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val PROGRESS_MIN_INTERVAL_MS = 50L

        internal fun normalizeVersion(version: String): String {
            return version.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore("+")
        }

        private data class SemVer(
            val major: Int,
            val minor: Int,
            val patch: Int,
            val preRelease: String?
        )

        private fun parseSemVer(raw: String): SemVer? {
            val cleaned = normalizeVersion(raw)
            if (cleaned.isEmpty()) return null
            val dashIndex = cleaned.indexOf('-')
            val core = if (dashIndex >= 0) cleaned.substring(0, dashIndex) else cleaned
            val preRelease = if (dashIndex >= 0) cleaned.substring(dashIndex + 1).takeIf { it.isNotEmpty() } else null

            val parts = core.split(".")
            if (parts.isEmpty() || parts.size > 3) return null
            val numbers = parts.map { it.toIntOrNull() ?: return null }
            return SemVer(
                major = numbers[0],
                minor = numbers.getOrElse(1) { 0 },
                patch = numbers.getOrElse(2) { 0 },
                preRelease = preRelease
            )
        }

        internal fun isNewerVersion(current: String, latest: String): Boolean {
            val c = parseSemVer(current) ?: return false
            val l = parseSemVer(latest) ?: return false

            if (l.major != c.major) return l.major > c.major
            if (l.minor != c.minor) return l.minor > c.minor
            if (l.patch != c.patch) return l.patch > c.patch

            // Core versions are equal: stable (preRelease == null) > pre-release (preRelease != null)
            return when {
                c.preRelease != null && l.preRelease == null -> true
                c.preRelease == null && l.preRelease != null -> false
                c.preRelease != null && l.preRelease != null -> l.preRelease > c.preRelease
                else -> false
            }
        }

        internal fun selectBestApkAsset(
            assets: JSONArray,
            supportedAbis: Array<String> = Build.SUPPORTED_ABIS
        ): SelectedApkAsset? {
            val apkAssets = mutableListOf<JSONObject>()
            val allAssets = mutableListOf<JSONObject>()

            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                allAssets.add(asset)
                val name = asset.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkAssets.add(asset)
                }
            }

            if (apkAssets.isEmpty()) return null

            val chosen = if (apkAssets.size == 1) {
                apkAssets[0]
            } else {
                var abiMatch: JSONObject? = null
                for (abi in supportedAbis) {
                    abiMatch = apkAssets.firstOrNull {
                        it.optString("name", "").contains(abi, ignoreCase = true)
                    }
                    if (abiMatch != null) break
                }
                abiMatch
                    ?: apkAssets.firstOrNull { it.optString("name", "").contains("universal", ignoreCase = true) }
                    ?: apkAssets[0]
            }

            val name = chosen.optString("name", "")
            val downloadUrl = chosen.optString("browser_download_url", "").takeIf { it.isNotBlank() } ?: return null
            val sizeBytes = chosen.optLong("size", 0L)

            // Extract SHA-256 from GitHub's asset.digest ("sha256:...") if present
            val digestRaw = chosen.optString("digest", "")
            val sha256FromDigest = if (digestRaw.startsWith("sha256:", ignoreCase = true)) {
                digestRaw.substringAfter(":").trim().lowercase().takeIf { it.length == 64 }
            } else {
                null
            }

            return SelectedApkAsset(
                name = name,
                downloadUrl = downloadUrl,
                sizeBytes = sizeBytes,
                sha256Expected = sha256FromDigest
            )
        }
    }

    fun getSkippedVersion(): String? = prefs.getString(KEY_SKIPPED_VERSION, null)

    fun skipVersion(version: String) {
        prefs.edit().putString(KEY_SKIPPED_VERSION, normalizeVersion(version)).apply()
    }

    fun getNotifiedVersion(): String? = prefs.getString(KEY_NOTIFIED_VERSION, null)

    fun markNotified(version: String) {
        prefs.edit().putString(KEY_NOTIFIED_VERSION, normalizeVersion(version)).apply()
    }

    suspend fun checkForUpdates(force: Boolean = false): UpdateInfo = withContext(Dispatchers.IO) {
        val currentVersion = BuildConfig.VERSION_NAME
        val now = System.currentTimeMillis()
        val lastChecked = prefs.getLong(KEY_LAST_CHECKED_AT, 0L)
        val cachedJson = prefs.getString(KEY_CACHED_JSON, null)

        // Silent startup cooldown guard
        if (!force && cachedJson != null && (now - lastChecked) < COOLDOWN_MS) {
            return@withContext parseReleaseJson(cachedJson, currentVersion, respectSkipped = true)
        }

        var connection: HttpURLConnection? = null
        try {
            val url = URL(GITHUB_API_URL)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Sifer/${BuildConfig.VERSION_NAME}")
                prefs.getString(KEY_ETAG, null)?.let { etag ->
                    setRequestProperty("If-None-Match", etag)
                }
            }

            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED && cachedJson != null) {
                prefs.edit().putLong(KEY_LAST_CHECKED_AT, now).apply()
                return@withContext parseReleaseJson(cachedJson, currentVersion, respectSkipped = !force)
            }

            if (code != HttpURLConnection.HTTP_OK) {
                return@withContext UpdateInfo(
                    hasUpdate = false,
                    latestVersion = "",
                    currentVersion = currentVersion,
                    downloadUrl = null,
                    isError = true
                )
            }

            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val newEtag = connection.getHeaderField("ETag")
            prefs.edit().apply {
                putString(KEY_CACHED_JSON, response)
                putLong(KEY_LAST_CHECKED_AT, now)
                if (!newEtag.isNullOrBlank()) putString(KEY_ETAG, newEtag)
            }.apply()

            parseReleaseJson(response, currentVersion, respectSkipped = !force)
        } catch (e: Exception) {
            UpdateInfo(
                hasUpdate = false,
                latestVersion = "",
                currentVersion = currentVersion,
                downloadUrl = null,
                isError = true
            )
        } finally {
            connection?.disconnect()
        }
    }

    private suspend fun parseReleaseJson(
        jsonString: String,
        currentVersion: String,
        respectSkipped: Boolean
    ): UpdateInfo {
        return try {
            val json = JSONObject(jsonString)
            if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                return UpdateInfo(false, "", currentVersion, null)
            }

            val latestVersion = normalizeVersion(json.optString("tag_name", ""))
            val releasePageUrl = json.optString("html_url", RELEASES_PAGE_URL)
            val releaseNotes = json.optString("body", "Bug fixes and improvements.")
                .ifBlank { "Bug fixes and improvements." }

            val assets = json.optJSONArray("assets") ?: JSONArray()
            val selectedApk = selectBestApkAsset(assets)

            // Fallback: check for a .sha256 sidecar asset if GitHub digest wasn't present
            var sha256 = selectedApk?.sha256Expected
            if (sha256 == null && selectedApk != null) {
                sha256 = fetchSidecarSha256(assets, selectedApk.name)
            }

            val isNewer = isNewerVersion(currentVersion, latestVersion)
            val isSkipped = respectSkipped && (latestVersion == getSkippedVersion())
            val hasUpdate = isNewer && !isSkipped && selectedApk != null

            UpdateInfo(
                hasUpdate = hasUpdate,
                latestVersion = latestVersion,
                currentVersion = currentVersion,
                downloadUrl = selectedApk?.downloadUrl,
                releaseNotes = releaseNotes,
                releasePageUrl = releasePageUrl,
                assetSizeBytes = selectedApk?.sizeBytes ?: 0L,
                sha256Expected = sha256
            )
        } catch (e: Exception) {
            UpdateInfo(false, "", currentVersion, null, isError = true)
        }
    }

    private fun fetchSidecarSha256(assets: JSONArray, apkName: String): String? {
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            if (name.equals("$apkName.sha256", ignoreCase = true) ||
                name.equals("sha256sums.txt", ignoreCase = true)
            ) {
                val urlStr = asset.optString("browser_download_url", "").takeIf { it.isNotBlank() } ?: continue
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5_000
                        readTimeout = 5_000
                        instanceFollowRedirects = true
                    }
                    if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                        val content = conn.inputStream.bufferedReader().use { it.readText() }
                        val regex = Regex("([a-fA-F0-9]{64})")
                        val lines = content.lines()
                        val matchingLine = lines.firstOrNull { it.contains(apkName, ignoreCase = true) }
                            ?: lines.firstOrNull()
                        val match = matchingLine?.let { regex.find(it)?.groupValues?.get(1) }
                        if (match != null) return match.lowercase()
                    }
                } catch (_: Exception) {
                    // Sidecar checksum optional; ignore failure
                } finally {
                    conn?.disconnect()
                }
            }
        }
        return null
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun requestInstallPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${appContext.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }
    }

    suspend fun downloadApkWithProgress(
        urlString: String,
        version: String,
        expectedSha256: String? = null,
        onProgress: (Float) -> Unit,
        onComplete: (File) -> Unit,
        onError: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            var redirectCount = 0
            val maxRedirects = 5
            var url = URL(urlString)
            var status: Int

            while (true) {
                connection = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("User-Agent", "Sifer/${BuildConfig.VERSION_NAME}")
                }
                connection.connect()

                status = connection.responseCode
                if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                    status == HttpURLConnection.HTTP_MOVED_PERM ||
                    status == HttpURLConnection.HTTP_SEE_OTHER ||
                    status == 307 || status == 308
                ) {
                    val newUrl = connection.getHeaderField("Location")
                    connection.disconnect()
                    connection = null
                    if (newUrl.isNullOrBlank() || redirectCount >= maxRedirects) {
                        withContext(Dispatchers.Main) {
                            onError(if (newUrl.isNullOrBlank()) "Invalid redirect" else "Too many redirects")
                        }
                        return@withContext
                    }
                    url = URL(url, newUrl)
                    redirectCount++
                    continue
                }
                break
            }

            if (status != HttpURLConnection.HTTP_OK) {
                withContext(Dispatchers.Main) { onError("Server returned code $status") }
                return@withContext
            }

            val fileLength = connection!!.contentLength.toLong()
            val updatesDir = File(appContext.cacheDir, "updates").apply { if (!exists()) mkdirs() }
            val safeVersion = normalizeVersion(version).ifBlank { "latest" }
            val targetFile = File(updatesDir, "update-$safeVersion.apk")
            val tempFile = File(updatesDir, "update-$safeVersion.apk.tmp")
            if (tempFile.exists()) tempFile.delete()
            if (targetFile.exists()) targetFile.delete()

            val digest = if (expectedSha256 != null) MessageDigest.getInstance("SHA-256") else null

            connection.inputStream.use { input ->
                tempFile.outputStream().use { output ->
                    val data = ByteArray(8192)
                    var total = 0L
                    var lastPercent = -1
                    var lastEmitMs = 0L
                    var count: Int

                    while (input.read(data).also { count = it } != -1) {
                        total += count
                        output.write(data, 0, count)
                        digest?.update(data, 0, count)

                        if (fileLength > 0) {
                            val progress = (total.toFloat() / fileLength.toFloat()).coerceIn(0f, 1f)
                            val percent = (progress * 100).toInt()
                            val now = System.currentTimeMillis()
                            if (percent != lastPercent && (percent == 100 || (now - lastEmitMs) >= PROGRESS_MIN_INTERVAL_MS)) {
                                lastPercent = percent
                                lastEmitMs = now
                                withContext(Dispatchers.Main) { onProgress(progress) }
                            }
                        }
                    }
                    output.flush()
                }
            }

            if (!tempFile.exists() || tempFile.length() == 0L || (fileLength > 0 && tempFile.length() != fileLength)) {
                tempFile.delete()
                withContext(Dispatchers.Main) { onError("Incomplete APK download") }
                return@withContext
            }

            if (digest != null && expectedSha256 != null) {
                val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                    tempFile.delete()
                    withContext(Dispatchers.Main) { onError("APK checksum verification failed") }
                    return@withContext
                }
            }

            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            withContext(Dispatchers.Main) {
                onComplete(targetFile)
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                onError(e.localizedMessage ?: "Unknown download error")
            }
        } finally {
            connection?.disconnect()
        }
    }

    fun cleanupOldApks() {
        val updatesDir = File(appContext.cacheDir, "updates")
        if (!updatesDir.exists()) return
        val currentVersion = BuildConfig.VERSION_NAME
        updatesDir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".tmp")) {
                file.delete()
            } else if (file.name.startsWith("update-") && file.name.endsWith(".apk")) {
                val ver = file.name.removePrefix("update-").removeSuffix(".apk")
                if (!isNewerVersion(currentVersion, ver)) {
                    file.delete()
                }
            }
        }
    }

    fun installApk(file: File) {
        if (file.exists()) {
            val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }
    }
}

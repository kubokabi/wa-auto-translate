package com.watranslate.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val versionName: String,
    val changelog: String,
    val downloadUrl: String,
    val fileSizeBytes: Long
)

object AppUpdater {

    const val GITHUB_OWNER = "kubokabi"
    const val GITHUB_REPO = "wa-auto-translate"

    private val noRedirectClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * Pure Kotlin semantic version comparator (e.g. "v1.0.2" > "1.0.1").
     */
    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val remoteParts = parseVersionParts(remoteTag)
        val currentParts = parseVersionParts(currentVersion)
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
            .split(".")
            .mapNotNull { it.toIntOrNull() }
    }

    /**
     * Checks latest GitHub release via web redirect (github.com/.../releases/latest)
     * to completely avoid api.github.com's 60/hour unauthenticated HTTP 403 rate limit!
     */
    suspend fun checkForUpdate(
        currentVersion: String,
        owner: String = GITHUB_OWNER,
        repo: String = GITHUB_REPO
    ): Result<ReleaseInfo?> = withContext(Dispatchers.IO) {
        try {
            val latestWebUrl = "https://github.com/$owner/$repo/releases/latest"
            val request = Request.Builder()
                .url(latestWebUrl)
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "ATrans-Android")
                .build()

            noRedirectClient.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    return@withContext Result.success(null)
                }
                val location = response.header("Location").orEmpty()
                if (location.isBlank() || !location.contains("/releases/tag/")) {
                    if (!response.isSuccessful && response.code !in 300..399) {
                        return@withContext Result.failure(RuntimeException("HTTP ${response.code}"))
                    }
                    return@withContext Result.success(null)
                }

                val tagName = location.substringAfter("/releases/tag/").substringBefore("?").trim()
                if (tagName.isBlank() || !isNewerVersion(tagName, currentVersion)) {
                    return@withContext Result.success(null)
                }

                val cleanVersion = tagName.removePrefix("v").removePrefix("V")
                val apkUrl = "https://github.com/$owner/$repo/releases/download/$tagName/atrans-v$cleanVersion.apk"

                Result.success(
                    ReleaseInfo(
                        versionName = cleanVersion,
                        changelog = "ATrans v$cleanVersion tersedia. Perbaikan dan peningkatan terbaru siap dipasang tanpa uninstall.",
                        downloadUrl = apkUrl,
                        fileSizeBytes = 0L
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updatesDir, "atrans-update.apk")
            if (outFile.exists()) outFile.delete()

            val request = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", "ATrans-Android")
                .build()

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(RuntimeException("Gagal mengunduh APK (HTTP ${response.code})"))
                }
                val body = response.body ?: return@withContext Result.failure(RuntimeException("File APK kosong"))
                val totalBytes = body.contentLength()
                var downloaded = 0L
                var lastReportedPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct - lastReportedPct >= 2 || pct == 100) {
                                    lastReportedPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            }
                        }
                    }
                }
                withContext(Dispatchers.Main) { onProgress(100) }
                Result.success(outFile)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun openInstallUnknownAppsSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun launchApkInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}

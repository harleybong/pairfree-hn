package io.github.omegadestroyer.pairfree.wear

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.coroutineContext

internal data class WearRelease(val version: String, val apkName: String, val apkUrl: String, val apkSize: Long)

/**
 * Direct update on the watch, only after the user taps Update: ask GitHub for
 * the latest Sonin release, download that release's exact Wear APK, verify its
 * size, and hand it to Android's installer. No polling and no background work.
 */
internal object WearUpdates {
    private const val LATEST_URL = "https://api.github.com/repos/harleybong/pairfree-hn/releases/latest"
    private const val APK_MIME = "application/vnd.android.package-archive"

    fun currentVersion(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull().orEmpty()

    fun parseLatest(text: String): WearRelease? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val version = root.optString("tag_name").removePrefix("v")
        if (!Regex("\\d+\\.\\d+\\.\\d+").matches(version)) return null
        val apkName = "sonin-wear-v$version.apk"
        val assets = root.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (asset.optString("name") != apkName) continue
            val url = asset.optString("browser_download_url")
            if (!url.startsWith("https://")) return null
            return WearRelease(version, apkName, url, asset.optLong("size", -1L))
        }
        return null
    }

    fun isNewer(latest: String, current: String): Boolean {
        fun parts(version: String): List<Int>? {
            val numbers = version.removePrefix("v").substringBefore('-').split('.')
            if (numbers.isEmpty() || numbers.any { it.isEmpty() }) return null
            return numbers.map { it.toIntOrNull() ?: return null }
        }
        val a = parts(latest) ?: return false
        val b = parts(current) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    suspend fun fetchLatest(): WearRelease = withContext(Dispatchers.IO) {
        val connection = open(LATEST_URL)
        try {
            if (connection.responseCode !in 200..299) throw IOException("GitHub ${connection.responseCode}")
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseLatest(text) ?: throw IOException("No Wear APK in latest release")
        } finally {
            connection.disconnect()
        }
    }

    suspend fun download(context: Context, release: WearRelease, onProgress: (Int?) -> Unit): File =
        withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, "updates").apply { mkdirs() }
            val partial = File(directory, "${release.apkName}.part")
            val target = File(directory, release.apkName)
            val connection = open(release.apkUrl)
            try {
                if (connection.responseCode !in 200..299) {
                    throw IOException("Download ${connection.responseCode}")
                }
                val total = release.apkSize.takeIf { it > 0 } ?: connection.contentLengthLong
                var copied = 0L
                var shown: Int? = null
                onProgress(null)
                connection.inputStream.use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            val percent = if (total > 0) {
                                ((copied * 100) / total).toInt().coerceIn(0, 100)
                            } else null
                            if (percent != shown) {
                                shown = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
                if (total > 0 && copied != total) throw IOException("Download size mismatch")
                if (target.exists() && !target.delete()) throw IOException("Old download kept")
                if (!partial.renameTo(target)) throw IOException("Download not finished")
                target
            } catch (e: CancellationException) {
                partial.delete()
                throw e
            } catch (e: Exception) {
                partial.delete()
                throw e
            } finally {
                connection.disconnect()
            }
        }

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun installerIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .apply { clipData = ClipData.newUri(context.contentResolver, file.name, uri) }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Sonin Wear")
        }
}

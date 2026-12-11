package io.github.omegadestroyer.pairfree.update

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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.coroutines.coroutineContext

/** A PairFree-HN release on GitHub, as the Android update check reads it. */
internal data class AndroidRelease(
    /** The version, `x.y.z`. */
    val version: String,
    /** The release notes, as written on GitHub. */
    val notes: String,
    /** The Android package in the release, or null when the release has none. */
    val apkName: String?,
    /** Where that package downloads from, or null when the release has none. */
    val apkUrl: String?,
)

/**
 * The Android app's update check: the only network use in PairFree, and only when the user taps
 * the update button. It asks GitHub for the fork's latest release, downloads that release's APK
 * when the user asks, and hands the file to Android's installer. Nothing about the user or the
 * earbuds is sent.
 */
internal object AppUpdates {
    const val LATEST_URL = "https://api.github.com/repos/harleybong/pairfree-hn/releases/latest"

    private const val APK_MIME = "application/vnd.android.package-archive"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The installed app's version name, read the same way the reports read it. */
    fun currentVersion(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull()
            .orEmpty()

    /** Reads GitHub's answer for the latest release, or null when it is not one. */
    fun parseLatest(text: String): AndroidRelease? {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        val tag = (root["tag_name"] as? JsonPrimitive)?.contentOrNull ?: return null
        val version = tag.removePrefix("v")
        if (!Regex("\\d+\\.\\d+\\.\\d+").matches(version)) return null
        val notes = (root["body"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val assets = (root["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val apkName = "pairfreehn-v$version.apk"
        val apkUrl = assets
            .firstOrNull { (it["name"] as? JsonPrimitive)?.contentOrNull == apkName }
            ?.let { (it["browser_download_url"] as? JsonPrimitive)?.contentOrNull }
            ?.takeIf { it.startsWith("https://") }
        return AndroidRelease(
            version = version,
            notes = notes,
            apkName = apkName.takeIf { apkUrl != null },
            apkUrl = apkUrl,
        )
    }

    /** True when version [latest] is newer than [current], both `x.y.z` (a `-dev` suffix is ignored). */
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

    /** Asks GitHub for the latest release. Throws when the network or the answer fails. */
    suspend fun fetchLatest(): AndroidRelease = withContext(Dispatchers.IO) {
        val connection = open(LATEST_URL)
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("GitHub answered ${connection.responseCode}")
            }
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseLatest(text) ?: throw IOException("GitHub's answer was not a release")
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Downloads [release]'s APK into the app's cache. [onProgress] gets a percentage, or null
     * while the size is unknown. The finished file is returned; a failed download leaves nothing
     * the installer could be handed by mistake.
     */
    suspend fun download(
        context: Context,
        release: AndroidRelease,
        onProgress: (Int?) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val url = release.apkUrl ?: throw IOException("The release has no Android package")
        val name = release.apkName ?: throw IOException("The release has no Android package")
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val partial = File(directory, "$name.part")
        val target = File(directory, name)
        val connection = open(url)
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("The download answered ${connection.responseCode}")
            }
            val total = connection.contentLengthLong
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
                        } else {
                            null
                        }
                        if (percent != shown) {
                            shown = percent
                            onProgress(percent)
                        }
                    }
                }
            }
            if (target.exists() && !target.delete()) throw IOException("The old download could not be replaced")
            if (!partial.renameTo(target)) throw IOException("The download could not be finished")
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

    /** True when Android lets this app ask its installer to install a downloaded package. */
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Android's screen where the user allows this app to install packages. */
    fun installPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Android's installer, handed [file] through the app's file provider. */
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
            setRequestProperty("User-Agent", "PairFree-HN Android")
        }
}

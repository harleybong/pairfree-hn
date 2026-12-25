@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.linux

import io.github.omegadestroyer.pairfree.shell.ReleaseInfo
import io.github.omegadestroyer.pairfree.shell.UpdateKey
import io.github.omegadestroyer.pairfree.shell.Updates
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.writeString
import platform.posix.O_CREAT
import platform.posix.O_NOFOLLOW
import platform.posix.O_TRUNC
import platform.posix.O_WRONLY
import platform.posix.close as closeFile
import platform.posix.fchmod as fchmodFile
import platform.posix.fsync as fsyncFile
import platform.posix.getenv
import platform.posix.mkdtemp
import platform.posix.open as openFile
import platform.posix.rename
import platform.posix.write as writeFile

/**
 * The update check and the swap of the program on Linux. The release tarball (or, when running from an AppImage, the AppImage) and its
 * signature come from GitHub over HTTPS; only a file whose signature checks against the release key the program carries is installed.
 */
internal object SelfUpdate {
    private const val MAX_BYTES = 200L * 1024 * 1024
    private const val MAX_BYTES_TEXT = "209715200"
    private const val NOT_WRITABLE = "the program's folder is not writable, use the installer"

    /** Why an update did not install, in the language in use (the shared screen wraps it in its own sentence). */
    internal fun reason(language: String, key: String): String {
        val pt = language.startsWith("pt", ignoreCase = true)
        val es = language.startsWith("es", ignoreCase = true)
        return when (key) {
            "cancelled" -> if (pt) "cancelado" else if (es) "cancelado" else "cancelled"
            "download" -> if (pt) "o download falhou" else if (es) "la descarga falló" else "download failed"
            "signature" -> if (pt) "a assinatura não confere" else if (es) "la firma no coincide" else "signature does not match"
            "write" -> if (pt) "a pasta do programa não permite gravar, use o instalador" else if (es) "la carpeta del programa no permite escribir, usa el instalador" else NOT_WRITABLE
            "missing" -> if (pt) "a versão não traz o arquivo necessário" else if (es) "la versión no trae el archivo necesario" else "the release has no file for this copy"
            "tools" -> if (pt) "faltam ferramentas para conferir a atualização" else if (es) "faltan herramientas para comprobar la actualización" else "tools are needed to check the update"
            else -> if (pt) "não foi possível atualizar" else if (es) "no se pudo actualizar" else "could not update"
        }
    }

    fun fetchLatestRelease(): ReleaseInfo? {
        val text = downloadText(Updates.LATEST_URL) ?: return null
        return Updates.parseLatest(text) {
            if (runningFromAppImage()) Updates.linuxAppImageName(it, linuxArch()) else Updates.linuxProgramName(it, linuxArch())
        }
    }

    /** Asks QCY's server about a newer firmware; the answer text, or null. Only the model and version go out. */
    fun fetchQcyFirmware(vendorId: Int, current: String): String? {
        val body = io.github.omegadestroyer.pairfree.brands.QcyFirmware.requestBody(vendorId, current)
        val url = io.github.omegadestroyer.pairfree.brands.QcyFirmware.URL
        for (command in listOf(
            listOf(
                "curl", "-fsSL", "--proto", "=https", "--tlsv1.2", "--connect-timeout", "20", "--max-time", "60",
                "-H", "Content-Type: application/json", "--data", body, url,
            ),
            listOf("wget", "-q", "--https-only", "--timeout=60", "--header=Content-Type: application/json", "--post-data=$body", "-O-", url),
        )) {
            if (!hasProgram(command.first())) continue
            capture(command)?.let { return it }
        }
        return null
    }

    /**
     * Downloads [release]'s tarball (or AppImage, when running from one) and signature, checks the signature, replaces the
     * running program and returns null.
     * Otherwise returns a short reason for the screen. The settings file is never touched.
     */
    internal fun install(
        release: ReleaseInfo,
        download: ((String, Path) -> Boolean)? = null,
        executable: () -> String? = ::installedProgramPath,
        appImage: Boolean = runningFromAppImage(),
        keyX: String = UpdateKey.X,
        keyY: String = UpdateKey.Y,
        language: String = "en",
        onProgress: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): String? {
        if (keyX.length != 64 || keyY.length != 64) return reason(language, "missing")
        val programUrl = release.programUrl ?: return reason(language, "missing")
        val signatureUrl = release.signatureUrl ?: return reason(language, "missing")
        if (!programUrl.startsWith("https://") || !signatureUrl.startsWith("https://")) return reason(language, "download")
        if (!hasProgram("openssl") || (!appImage && !hasProgram("tar"))) return reason(language, "tools")

        val folder = temporaryFolder() ?: return reason(language, "write")
        try {
            val archiveName = if (appImage) "PairFree.AppImage" else "PairFree.tar.gz"
            val archive = Path(folder, archiveName)
            val signature = Path(folder, "$archiveName.sig")
            // The real download reports its progress and can be cancelled; a test's download is instant.
            val fetched = if (download == null) {
                downloadFile(programUrl, archive, onProgress, isCancelled)
            } else {
                onProgress(50)
                download(programUrl, archive)
            }
            if (!fetched) return reason(language, if (isCancelled()) "cancelled" else "download")
            if (!(download?.invoke(signatureUrl, signature) ?: downloadFile(signatureUrl, signature))) return reason(language, "download")
            if (isCancelled()) return reason(language, "cancelled")
            val bytes = try {
                readBytes(signature)
            } catch (_: Exception) {
                return reason(language, "download")
            }
            if (bytes.size != 64) return reason(language, "signature")
            val verified = try {
                verify(archive, bytes, folder, keyX, keyY)
            } catch (_: Exception) {
                false
            }
            if (!verified) return reason(language, "signature")
            if (isCancelled()) return reason(language, "cancelled")
            onProgress(90)
            // An AppImage is the program itself: its signature was checked above, so it goes into the old file's place as it is.
            val fresh = if (appImage) archive else extract(archive, folder, release.version) ?: return reason(language, "write")
            val exe = executable() ?: return reason(language, "write")
            val why = replaceProgram(exe, fresh)
            if (why == null) onProgress(100)
            return if (why == null) null else reason(language, "write")
        } finally {
            deleteRecursively(folder)
        }
    }


    /** Puts [fresh] in [executable]'s place, keeping the old program as `.old` for the next start to remove. */
    internal fun replaceProgram(executable: String, fresh: Path): String? {
        val next = Path("$executable.new")
        val old = Path("$executable.old")
        val data = try {
            readBytes(fresh)
        } catch (_: Exception) {
            return NOT_WRITABLE
        }
        // O_NOFOLLOW: a `.new` someone left as a symlink must not redirect the write outside the program's folder.
        if (!writeNew(next, data)) return NOT_WRITABLE
        return try {
            SystemFileSystem.delete(old, mustExist = false)
            if (rename(executable, old.toString()) != 0) {
                SystemFileSystem.delete(next, mustExist = false)
                return NOT_WRITABLE
            }
            if (rename(next.toString(), executable) != 0) {
                rename(old.toString(), executable)
                SystemFileSystem.delete(next, mustExist = false)
                return NOT_WRITABLE
            }
            return null
        } catch (_: Exception) {
            try {
                SystemFileSystem.delete(next, mustExist = false)
            } catch (_: Exception) {
            }
            NOT_WRITABLE
        }
    }

    private fun writeNew(path: Path, data: ByteArray): Boolean {
        val fd = openFile(path.toString(), O_WRONLY or O_CREAT or O_TRUNC or O_NOFOLLOW, 0x1EDu /* 0755 */)
        if (fd < 0) return false
        try {
            data.usePinned { pinned ->
                var offset = 0
                while (offset < data.size) {
                    val count = writeFile(fd, pinned.addressOf(offset), (data.size - offset).convert())
                    if (count <= 0) return false
                    offset += count.toInt()
                }
            }
            // fsync before the rename: a crash after it must not leave an empty program in place.
            return fchmodFile(fd, 0x1EDu /* 0755 */) == 0 && fsyncFile(fd) == 0
        } finally {
            closeFile(fd)
        }
    }

    private fun downloadText(url: String): String? {
        for (command in listOf(
            listOf("curl", "-fsSL", "--proto", "=https", "--tlsv1.2", "--connect-timeout", "20", "--max-time", "60", "--max-filesize", MAX_BYTES_TEXT, url),
            listOf("wget", "-q", "--https-only", "--timeout=60", "-O-", url),
        )) {
            if (!hasProgram(command.first())) continue
            capture(command)?.let { return it }
        }
        return null
    }

    private fun downloadFile(
        url: String,
        target: Path,
        onProgress: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Boolean {
        if (!url.startsWith("https://")) return false
        for (command in listOf(
            listOf(
                "curl", "-fsSL", "--proto", "=https", "--tlsv1.2", "--connect-timeout", "20", "--max-time", "300",
                "--max-filesize", MAX_BYTES_TEXT, "-o", target.toString(), url,
            ),
            listOf("wget", "-q", "--https-only", "--timeout=60", "-O", target.toString(), url),
        )) {
            if (!hasProgram(command.first())) continue
            if (isCancelled()) return false
            // Progress from the size on disk against the size the server declared, to 80 while
            // downloading; the checking and swapping that follow report the rest. Without a declared
            // size it still moves, so a long download never looks stuck.
            val expected = expectedSize(url)
            var ticks = 0
            val done = runCancellable(command, isCancelled) {
                val size = SystemFileSystem.metadataOrNull(target)?.size ?: 0L
                ticks++
                onProgress(
                    if (expected != null && expected > 0) (size * 80 / expected).toInt().coerceIn(0, 80)
                    else minOf(79, ticks / 5),
                )
            }
            if (!done) {
                try { SystemFileSystem.delete(target, mustExist = false) } catch (_: Exception) { }
                if (isCancelled()) return false
                continue
            }
            val size = SystemFileSystem.metadataOrNull(target)?.size ?: return false
            return size in 1..MAX_BYTES
        }
        return false
    }

    /** The size the server declares for [url], from a HEAD request; null when it declares none. */
    private fun expectedSize(url: String): Long? {
        if (!hasProgram("curl")) return null
        val head = capture(listOf("curl", "-fsSIL", "--proto", "=https", "--tlsv1.2", "--connect-timeout", "20", "--max-time", "60", url))
            ?: return null
        return head.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.startsWith("content-length:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.toLongOrNull()
    }

    internal fun verify(archive: Path, signature: ByteArray, folder: Path, keyX: String = UpdateKey.X, keyY: String = UpdateKey.Y): Boolean {
        if (signature.size != 64 || keyX.length != 64 || keyY.length != 64) return false
        val hex = signature.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        val sigConf = Path(folder, "sig.conf")
        val keyConf = Path(folder, "key.conf")
        val sigDer = Path(folder, "sig.der")
        val keyDer = Path(folder, "key.der")
        writeText(sigConf, "asn1=SEQUENCE:rs\n[rs]\nr=INTEGER:0x${hex.substring(0, 64)}\ns=INTEGER:0x${hex.substring(64)}\n")
        writeText(
            keyConf,
            "asn1=SEQUENCE:spki\n[spki]\nalg=SEQUENCE:alg\nkey=FORMAT:HEX,BITSTRING:04$keyX$keyY\n" +
                "[alg]\noid1=OID:id-ecPublicKey\noid2=OID:prime256v1\n",
        )
        if (capture(listOf("openssl", "asn1parse", "-genconf", sigConf.toString(), "-noout", "-out", sigDer.toString())) == null) return false
        if (capture(listOf("openssl", "asn1parse", "-genconf", keyConf.toString(), "-noout", "-out", keyDer.toString())) == null) return false
        return capture(
            listOf("openssl", "dgst", "-sha256", "-verify", keyDer.toString(), "-keyform", "DER", "-signature", sigDer.toString(), archive.toString()),
        ) != null
    }

    /** Unpacks `PairFree-<version>/PairFree` only, refusing a tarball with any other layout. */
    internal fun extract(archive: Path, folder: Path, version: String): Path? {
        val root = "PairFree-$version"
        val listing = capture(listOf("tar", "-tzf", archive.toString())) ?: return null
        val names = listing.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (names.isEmpty() || names.any { it != root && !it.startsWith("$root/") }) return null
        if ("$root/PairFree" !in names) return null
        if (capture(listOf("tar", "-xzf", archive.toString(), "-C", folder.toString(), "$root/PairFree")) == null) return null
        return Path(folder, root, "PairFree").takeIf { SystemFileSystem.exists(it) }
    }

    private fun temporaryFolder(): Path? = memScoped {
        val base = getenv("TMPDIR")?.toKString()?.takeIf { it.isNotBlank() } ?: "/tmp"
        val template = "$base/pairfree-update-XXXXXX"
        val buffer = allocArray<ByteVar>(template.length + 1)
        for (i in template.indices) buffer[i] = template[i].code.toByte()
        buffer[template.length] = 0
        val created = mkdtemp(buffer) ?: return@memScoped null
        Path(created.toKString())
    }

    private fun writeText(path: Path, text: String) = SystemFileSystem.sink(path).buffered().use { it.writeString(text) }

    private fun readBytes(path: Path): ByteArray = SystemFileSystem.source(path).buffered().use { it.readByteArray() }

    private fun deleteRecursively(path: Path) {
        val metadata = SystemFileSystem.metadataOrNull(path) ?: return
        if (metadata.isDirectory) {
            for (child in SystemFileSystem.list(path)) deleteRecursively(child)
        }
        try {
            SystemFileSystem.delete(path, mustExist = false)
        } catch (_: Exception) {
        }
    }
}

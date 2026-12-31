@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.windows

import io.github.omegadestroyer.pairfree.shell.Sha256
import io.github.omegadestroyer.pairfree.shell.UpdateKey
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.write
import platform.windows.CloseHandle
import platform.windows.CreateProcessW
import platform.windows.DeleteFileW
import platform.windows.GetEnvironmentVariableW
import platform.windows.GetModuleFileNameW
import platform.windows.ShellExecuteW
import platform.windows.SW_SHOWNORMAL
import platform.windows.GetProcAddress
import platform.windows.LoadLibraryW
import platform.windows.MoveFileExW
import platform.windows.OpenEventW
import platform.windows.PROCESS_INFORMATION
import platform.windows.STARTUPINFOW
import platform.windows.Sleep
import platform.windows.TerminateProcess
import platform.windows.WCHARVar
import platform.windows.WaitForSingleObject

/**
 * The update check and the swap of the program (docs/DESKTOP.md, section 6). The only network traffic of the desktop apps: a GET of GitHub's
 * release API and of the files of the release it names, through Windows' own HTTPS (WinHTTP), when the user allowed it. A download is
 * installed only when its signature checks against the release key the program carries ([UpdateKey]).
 */
internal object SelfUpdate {
    internal fun hex(hex: String) = hexBytes(hex)

    /** Why an update did not install, in the language in use (the shared screen wraps it in its own sentence). */
    internal fun reason(language: String, key: String): String {
        val pt = language.startsWith("pt", ignoreCase = true)
        val es = language.startsWith("es", ignoreCase = true)
        return when (key) {
            "cancelled" -> if (pt) "cancelado" else if (es) "cancelado" else "cancelled"
            "download" -> if (pt) "o download falhou" else if (es) "la descarga falló" else "download failed"
            "signature" -> if (pt) "a assinatura não confere" else if (es) "la firma no coincide" else "signature does not match"
            "write" -> if (pt) "não foi possível gravar o novo programa" else if (es) "no se pudo escribir el nuevo programa" else "could not write the new program"
            "start" -> if (pt) "o novo programa não abriu, o atual foi mantido" else if (es) "el nuevo programa no se abrió, se mantuvo el actual" else "the new program did not start, this copy was kept"
            "installer" -> if (pt) "não foi possível iniciar o instalador" else if (es) "no se pudo iniciar el instalador" else "could not start the installer"
            "store" -> if (pt) "esta cópia é atualizada pela Microsoft Store" else if (es) "esta copia se actualiza desde Microsoft Store" else "this install is updated by the Microsoft Store"
            "missing" -> if (pt) "a versão não traz o arquivo necessário" else if (es) "la versión no trae el archivo necesario" else "the release has no file for this copy"
            else -> if (pt) "não foi possível atualizar" else if (es) "no se pudo actualizar" else "could not update"
        }
    }

    private val winhttp by lazy { LoadLibraryW("winhttp.dll") }
    private val bcrypt by lazy { LoadLibraryW("bcrypt.dll") }

    private inline fun <reified F : Function<*>> http(name: String): CPointer<CFunction<F>> = GetProcAddress(winhttp, name)!!.reinterpret()

    /** A POST of [body] as JSON to [url]; the answer, or null when it could not be fetched. */
    fun postJson(url: String, body: String): ByteArray? = collect(url, "POST", body.encodeToByteArray())

    /** A GET of [url]; the body, or null when it could not be fetched (no network, a status other than 200). */
    fun get(url: String, accept: String? = null): ByteArray? = collect(url, "GET", null, accept)

    /**
     * A small answer whole in memory (the release list, a signature, a firmware answer), capped: a program
     * download never comes through here, it streams to its file in [downloadToFile].
     */
    private fun collect(url: String, method: String, body: ByteArray?, accept: String? = null): ByteArray? {
        val chunks = ArrayList<ByteArray>()
        var total = 0L
        val info = request(url, method, body, accept, null, null, MAX_SMALL_BYTES) { chunk, length ->
            chunks += chunk.copyOf(length)
            total += length
            true
        } ?: return null
        if (info.expected > 0 && total != info.expected) return null
        val all = ByteArray(total.toInt())
        var at = 0
        for (chunk in chunks) { chunk.copyInto(all, at); at += chunk.size }
        return all
    }

    /** What a download proved: how many bytes arrived, the size the server promised (-1 when it did not say) and their SHA-256. */
    internal class Downloaded(val total: Long, val expected: Long, val sha256: ByteArray)

    /**
     * Streams [url] into the file at [path], hashing as it goes: the program is never held whole in
     * memory, however large the release grows. The file is removed and null returned on any failure,
     * cancellation, a size over the cap, or a total that does not match the promised Content-Length.
     */
    internal fun downloadToFile(
        url: String,
        path: String,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ): Downloaded? {
        val hash = Sha256Stream()
        var total = 0L
        val sink = try {
            SystemFileSystem.sink(Path(path)).buffered()
        } catch (_: Exception) {
            return null
        }
        val info = try {
            sink.use { out ->
                request(url, "GET", null, null, onProgress, isCancelled, MAX_BYTES) { chunk, length ->
                    hash.update(chunk, length)
                    out.write(chunk.copyOf(length))
                    total += length
                    true
                }
            }
        } catch (_: Exception) {
            null
        }
        val onDisk = SystemFileSystem.metadataOrNull(Path(path))?.size
        if (info == null || onDisk != total || (info.expected > 0 && total != info.expected)) {
            DeleteFileW(path)
            return null
        }
        return Downloaded(total, info.expected, hash.digest())
    }

    private class ResponseInfo(val total: Long, val expected: Long)

    private fun request(
        url: String,
        method: String,
        body: ByteArray?,
        accept: String?,
        onProgress: ((Int) -> Unit)?,
        isCancelled: (() -> Boolean)?,
        maxBytes: Long,
        sink: (ByteArray, Int) -> Boolean,
    ): ResponseInfo? {
        if (!url.startsWith("https://")) return null
        val rest = url.removePrefix("https://")
        val host = rest.substringBefore('/')
        val path = "/" + rest.substringAfter('/', "")
        val open = http<(COpaquePointer?, UInt, COpaquePointer?, COpaquePointer?, UInt) -> COpaquePointer?>("WinHttpOpen")
        val connect = http<(COpaquePointer?, COpaquePointer?, UShort, UInt) -> COpaquePointer?>("WinHttpConnect")
        val openRequest = http<(COpaquePointer?, COpaquePointer?, COpaquePointer?, COpaquePointer?, COpaquePointer?, COpaquePointer?, UInt) -> COpaquePointer?>("WinHttpOpenRequest")
        val addHeaders = http<(COpaquePointer?, COpaquePointer?, UInt, UInt) -> Int>("WinHttpAddRequestHeaders")
        val send = http<(COpaquePointer?, COpaquePointer?, UInt, COpaquePointer?, UInt, UInt, ULong) -> Int>("WinHttpSendRequest")
        val receive = http<(COpaquePointer?, COpaquePointer?) -> Int>("WinHttpReceiveResponse")
        val query = http<(COpaquePointer?, UInt, COpaquePointer?, COpaquePointer?, CPointer<UIntVar>?, COpaquePointer?) -> Int>("WinHttpQueryHeaders")
        val read = http<(COpaquePointer?, COpaquePointer?, UInt, CPointer<UIntVar>?) -> Int>("WinHttpReadData")
        val close = http<(COpaquePointer?) -> Int>("WinHttpCloseHandle")
        return memScoped {
            // The program's name and version only: the release API asks for an agent, and nothing else about the user goes with it.
            val session = open("Sonin".wcstr.ptr, 4u /* automatic proxy */, null, null, 0u) ?: return@memScoped null
            val connection = connect(session, host.wcstr.ptr, 443u, 0u)
            val request = connection?.let { openRequest(it, method.wcstr.ptr, path.wcstr.ptr, null, null, null, 0x00800000u /* secure */) }
            try {
                if (request == null) return@memScoped null
                if (accept != null) addHeaders(request, "Accept: $accept".wcstr.ptr, UInt.MAX_VALUE, 0x20000000u /* add */)
                val sent = if (body == null) {
                    send(request, null, 0u, null, 0u, 0u, 0uL)
                } else {
                    addHeaders(request, "Content-Type: application/json".wcstr.ptr, UInt.MAX_VALUE, 0x20000000u /* add */)
                    val bytes = allocArray<ByteVar>(body.size)
                    for (i in body.indices) bytes[i] = body[i]
                    send(request, null, 0u, bytes, body.size.toUInt(), body.size.toUInt(), 0uL)
                }
                if (sent == 0 || receive(request, null) == 0) return@memScoped null
                val status = alloc<UIntVar>()
                val size = alloc<UIntVar>()
                size.value = 4u
                if (query(request, (19u or 0x20000000u), null, status.ptr, size.ptr, null) == 0) return@memScoped null
                if (status.value != 200u) return@memScoped null
                val length = alloc<UIntVar>()
                val lengthSize = alloc<UIntVar>()
                lengthSize.value = 4u
                val expected = if (query(request, (5u or 0x20000000u), null, length.ptr, lengthSize.ptr, null) != 0) {
                    length.value.toLong()
                } else {
                    -1L
                }
                if (expected > maxBytes) return@memScoped null
                val buffer = allocArray<ByteVar>(65536)
                val got = alloc<UIntVar>()
                var total = 0L
                while (true) {
                    if (isCancelled?.invoke() == true) return@memScoped null
                    // A failed read is a failure, not the end of the body: a truncated download
                    // must never be mistaken for a complete one.
                    if (read(request, buffer, 65536u, got.ptr) == 0) return@memScoped null
                    if (got.value == 0u) break
                    val count = got.value.toInt()
                    total += count
                    if (total > maxBytes) return@memScoped null
                    if (!sink(ByteArray(count) { buffer[it] }, count)) return@memScoped null
                    if (expected > 0) onProgress?.invoke(((total * 100) / expected).toInt().coerceIn(0, 100))
                }
                if (expected > 0 && total != expected) return@memScoped null
                ResponseInfo(total, expected)
            } finally {
                if (request != null) close(request)
                if (connection != null) close(connection)
                close(session)
            }
        }
    }

    private const val MAX_BYTES = 200L * 1024 * 1024
    private const val MAX_SMALL_BYTES = 8L * 1024 * 1024

    private fun hexBytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** True when [signature] (64 bytes, r then s) is the release key's ECDSA P-256 signature of the SHA-256 of [data]. */
    fun verify(data: ByteArray, signature: ByteArray, keyX: String = UpdateKey.X, keyY: String = UpdateKey.Y): Boolean =
        verifyDigest(Sha256.digest(data), signature, keyX, keyY)

    /** The same check against a digest computed while streaming, so the program never sits whole in memory. */
    fun verifyDigest(hash: ByteArray, signature: ByteArray, keyX: String = UpdateKey.X, keyY: String = UpdateKey.Y): Boolean {
        if (keyX.length != 64 || keyY.length != 64 || signature.size != 64 || hash.size != 32) return false
        val open = GetProcAddress(bcrypt, "BCryptOpenAlgorithmProvider")!!.reinterpret<CFunction<(CPointer<COpaquePointerVar>?, COpaquePointer?, COpaquePointer?, UInt) -> Int>>()
        val import = GetProcAddress(bcrypt, "BCryptImportKeyPair")!!.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<COpaquePointerVar>?, CPointer<ByteVar>?, UInt, UInt) -> Int>>()
        val verifySignature = GetProcAddress(bcrypt, "BCryptVerifySignature")!!.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, CPointer<ByteVar>?, UInt, CPointer<ByteVar>?, UInt, UInt) -> Int>>()
        val destroyKey = GetProcAddress(bcrypt, "BCryptDestroyKey")!!.reinterpret<CFunction<(COpaquePointer?) -> Int>>()
        val closeProvider = GetProcAddress(bcrypt, "BCryptCloseAlgorithmProvider")!!.reinterpret<CFunction<(COpaquePointer?, UInt) -> Int>>()
        return memScoped {
            val provider = alloc<COpaquePointerVar>()
            if (open(provider.ptr, "ECDSA_P256".wcstr.ptr, null, 0u) != 0) return@memScoped false
            try {
                // BCRYPT_ECCKEY_BLOB: the magic 'ECS1' (a public key for ECDSA P-256) and the size of a coordinate, then X and Y.
                val blob = allocArray<ByteVar>(8 + 64)
                val header = byteArrayOf(0x45, 0x43, 0x53, 0x31, 32, 0, 0, 0)
                for (i in header.indices) blob[i] = header[i]
                val xy = hexBytes(keyX) + hexBytes(keyY)
                for (i in xy.indices) blob[8 + i] = xy[i]
                val key = alloc<COpaquePointerVar>()
                if (import(provider.value, null, "ECCPUBLICBLOB".wcstr.ptr, key.ptr, blob, 72u, 0u) != 0) return@memScoped false
                val h = allocArray<ByteVar>(32)
                for (i in 0 until 32) h[i] = hash[i]
                val s = allocArray<ByteVar>(64)
                for (i in 0 until 64) s[i] = signature[i]
                val ok = verifySignature(key.value, null, h, 32u, s, 64u, 0u) == 0
                destroyKey(key.value)
                ok
            } finally {
                closeProvider(provider.value, 0u)
            }
        }
    }

    /** The program's own file path. */
    fun programPath(): String = memScoped {
        val buffer = allocArray<WCHARVar>(1024)
        GetModuleFileNameW(null, buffer, 1024u)
        buffer.toKString()
    }

    /**
     * Removes what an update left beside the program: the old copy of itself. True when nothing is left.
     * The old copy's file only goes once that copy has ended, so the caller retries briefly instead of
     * sleeping a fixed moment at every start.
     */
    fun cleanUp(): Boolean {
        if (InstallChannelWindows.isPackaged) return true
        val exe = programPath()
        DeleteFileW("$exe.old")
        DeleteFileW("$exe.new")
        return !SystemFileSystem.exists(Path("$exe.old")) && !SystemFileSystem.exists(Path("$exe.new"))
    }

    /**
     * The rename, finished on disk: a copy still called `PairFree.exe` (an older install updated in place, or the
     * legacy-named release file) renames itself to `Sonin.exe` beside it and starts that, returning true so this
     * copy ends. Windows lets a running program's file be renamed. When `Sonin.exe` is already there it is the
     * newer name of the same program, so it starts instead and the old file goes. Any failure leaves the program
     * running under its old name rather than not running at all. The single-instance mutex keeps its old name on
     * purpose, so the new copy and a still-running old one still find each other.
     */
    fun migrateProgramName(): Boolean {
        if (InstallChannelWindows.isPackaged) return false
        val exe = programPath()
        if (!exe.substringAfterLast('\\').equals("PairFree.exe", ignoreCase = true)) return false
        val folder = exe.substringBeforeLast('\\', ".")
        val target = "$folder\\Sonin.exe"
        if (!SystemFileSystem.exists(Path(target)) && MoveFileExW(exe, target, 0u) == 0) return false
        val started = memScoped {
            val startup = alloc<STARTUPINFOW>()
            startup.cb = sizeOf<STARTUPINFOW>().convert()
            val info = alloc<PROCESS_INFORMATION>()
            val ok = CreateProcessW(target, "\"$target\" --restarted".wcstr.ptr, null, null, 0, 0u, null, null, startup.ptr, info.ptr) != 0
            if (ok) {
                allowSetForegroundWindow(info.dwProcessId)
                CloseHandle(info.hProcess)
                CloseHandle(info.hThread)
            }
            ok
        }
        if (started && SystemFileSystem.exists(Path(exe))) DeleteFileW(exe)
        return started
    }

    /**
     * Downloads and installs [release]. A per-user copy swaps its signed exe in place. An all-users
     * copy never writes in Program Files itself: it downloads the signed installer, checks the same
     * release signature, and launches it with /ALLUSERS so scope, shortcuts, Run entry and the
     * uninstaller stay in the all-users scope. A Store copy is refused here as a second guard.
     * Returns why it did not install, or null when this copy should end for the new one.
     */
    fun install(
        release: io.github.omegadestroyer.pairfree.shell.ReleaseInfo,
        language: String = "en",
        onProgress: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        restartVisibility: String = "visible",
        prepareRestart: () -> Unit = {},
    ): String? {
        if (!UpdateKey.present) return reason(language, "missing")
        return when (InstallChannelWindows.channel) {
            io.github.omegadestroyer.pairfree.shell.InstallChannel.MICROSOFT_STORE -> reason(language, "store")
            io.github.omegadestroyer.pairfree.shell.InstallChannel.GITHUB_ALL_USERS ->
                installWithSetup(release, language, onProgress, isCancelled, restartVisibility)
            io.github.omegadestroyer.pairfree.shell.InstallChannel.GITHUB_PER_USER -> {
                val programUrl = release.programUrl ?: return reason(language, "missing")
                val signatureUrl = release.signatureUrl ?: return reason(language, "missing")
                val exe = programPath()
                val fresh = "$exe.new"
                val old = "$exe.old"
                // Streamed straight to the file it will become, hashed on the way, size checked
                // against what the server promised: never the whole program in memory.
                val downloaded = downloadToFile(programUrl, fresh, { onProgress(it * 8 / 10) }, isCancelled)
                    ?: return reason(language, if (isCancelled()) "cancelled" else "download")
                val signature = get(signatureUrl) ?: run {
                    DeleteFileW(fresh)
                    return reason(language, "download")
                }
                if (isCancelled()) {
                    DeleteFileW(fresh)
                    return reason(language, "cancelled")
                }
                if (!verifyDigest(downloaded.sha256, signature)) {
                    DeleteFileW(fresh)
                    return reason(language, "signature")
                }
                if (isCancelled()) {
                    DeleteFileW(fresh)
                    return reason(language, "cancelled")
                }
                onProgress(90)
                DeleteFileW(old)
                if (MoveFileExW(exe, old, 1u /* replace existing */) == 0) {
                    DeleteFileW(fresh)
                    return reason(language, "write")
                }
                if (MoveFileExW(fresh, exe, 1u) == 0) {
                    MoveFileExW(old, exe, 1u)
                    DeleteFileW(fresh)
                    return reason(language, "write")
                }
                // This copy lets go of the mutex, window and tray so the new one can open, then the
                // new one must prove it is ready (window at its size, tray icon in) before this copy
                // ends. A copy that crashes, hangs or never shows is stopped and this one put back.
                prepareRestart()
                onProgress(100)
                if (!startProgramAndWaitReady(exe, restartVisibility)) {
                    var moved = false
                    var tries = 0
                    while (!moved && tries < 20) {
                        moved = MoveFileExW(exe, fresh, 1u) != 0
                        if (!moved) Sleep(100u)
                        tries++
                    }
                    MoveFileExW(old, exe, 1u)
                    DeleteFileW(fresh)
                    return reason(language, "start")
                }
                null
            }
        }
    }

    private fun installWithSetup(
        release: io.github.omegadestroyer.pairfree.shell.ReleaseInfo,
        language: String,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
        restartVisibility: String,
    ): String? {
        val setupUrl = release.setupUrl ?: return reason(language, "missing")
        val signatureUrl = release.setupSignatureUrl ?: return reason(language, "missing")
        val temp = memScoped {
            val buffer = allocArray<WCHARVar>(1024)
            val n = GetEnvironmentVariableW("TEMP", buffer, 1024u)
            if (n == 0u) null else buffer.toKString()
        } ?: return reason(language, "write")
        val path = "$temp\\sonin-v${release.version}-setup.exe"
        val downloaded = downloadToFile(setupUrl, path, { onProgress(it * 8 / 10) }, isCancelled)
            ?: return reason(language, if (isCancelled()) "cancelled" else "download")
        val signature = get(signatureUrl) ?: run {
            DeleteFileW(path)
            return reason(language, "download")
        }
        if (isCancelled()) {
            DeleteFileW(path)
            return reason(language, "cancelled")
        }
        if (!verifyDigest(downloaded.sha256, signature)) {
            DeleteFileW(path)
            return reason(language, "signature")
        }
        if (isCancelled()) {
            DeleteFileW(path)
            return reason(language, "cancelled")
        }
        onProgress(90)
        onProgress(100)
        val relaunch = when (restartVisibility) {
            "hidden" -> "/SONINRELAUNCHTRAY"
            "minimized" -> "/SONINRELAUNCHMINIMIZED"
            else -> "/SONINRELAUNCHSHOW"
        }
        val launched = memScoped {
            // No /SUPPRESSMSGBOXES: a silent update that is blocked (scope, a running copy) must say
            // why instead of vanishing, and the installer relaunches this copy when it cannot proceed,
            // back where the user left it.
            val result = ShellExecuteW(
                null,
                "open",
                path,
                "/ALLUSERS /SILENT /NORESTART /CLOSEAPPLICATIONS $relaunch",
                temp,
                SW_SHOWNORMAL,
            )
            (result?.rawValue?.toLong() ?: 0L) > 32L
        }
        return if (launched) null else reason(language, "installer")
    }

    /**
     * Starts [exe] as the restarted copy, in the visibility the user left, hands it the foreground right
     * and waits until it proves it is up: its ready event, set once its window is at its fixed size in
     * the right place and its tray icon is in. False when Windows would not start it, it ended first, or
     * twenty seconds passed without the signal, in which case it is stopped so the caller can put the
     * previous copy back instead of leaving a hung or half-open program behind.
     */
    private fun startProgramAndWaitReady(exe: String, restartVisibility: String): Boolean = memScoped {
        val startup = alloc<STARTUPINFOW>()
        startup.cb = sizeOf<STARTUPINFOW>().convert()
        val info = alloc<PROCESS_INFORMATION>()
        val visibility = when (restartVisibility) {
            "hidden" -> "--tray"
            "minimized" -> "--minimized"
            else -> "--show"
        }
        val ok = CreateProcessW(exe, "\"$exe\" --restarted $visibility".wcstr.ptr, null, null, 0, 0u, null, null, startup.ptr, info.ptr) != 0
        if (!ok) return@memScoped false
        allowSetForegroundWindow(info.dwProcessId)
        CloseHandle(info.hThread)
        try {
            var waited = 0
            while (waited < 20_000) {
                val ready = OpenEventW(0x00100000u /* SYNCHRONIZE */, 0, "Local\\PairFree-ready-${info.dwProcessId}")
                if (ready != null) {
                    val signalled = WaitForSingleObject(ready, 0u) == 0u
                    CloseHandle(ready)
                    if (signalled) return@memScoped true
                }
                if (WaitForSingleObject(info.hProcess, 0u) == 0u) return@memScoped false
                Sleep(50u)
                waited += 50
            }
            TerminateProcess(info.hProcess, 1u)
            WaitForSingleObject(info.hProcess, 2_000u)
            false
        } finally {
            CloseHandle(info.hProcess)
        }
    }
}

/** True when this copy renamed itself from the pre-rename file name and started the renamed program; this copy then ends. */
fun migrateProgramName(): Boolean = SelfUpdate.migrateProgramName()

/** Moves a pre-rename start-with-Windows entry to the Sonin name and file, when it starts this program. */
fun migrateAutoStart() = AutoStart.migrate(SelfUpdate.programPath())

/**
 * One try at removing what an update left beside the program, with no fixed wait: after an update the
 * old copy may still be ending and its file locked, and the window's cleanup timer retries briefly
 * once it is up instead of every start paying a sleep.
 */
fun afterUpdateCleanUp(restarted: Boolean) {
    SelfUpdate.cleanUp()
}

/**
 * SHA-256 fed a chunk at a time, for a download streaming to its file: the same digest the shared
 * one-shot [Sha256] makes, without holding the whole program in memory to hash it.
 */
internal class Sha256Stream {
    private val state = intArrayOf(
        0x6a09e667, 0xbb67ae85.toInt(), 0x3c6ef372, 0xa54ff53a.toInt(),
        0x510e527f, 0x9b05688c.toInt(), 0x1f83d9ab, 0x5be0cd19,
    )
    private val block = ByteArray(64)
    private var blockLength = 0
    private var total = 0L

    fun update(bytes: ByteArray, length: Int = bytes.size) {
        var at = 0
        total += length
        while (at < length) {
            val take = minOf(64 - blockLength, length - at)
            bytes.copyInto(block, blockLength, at, at + take)
            blockLength += take
            at += take
            if (blockLength == 64) {
                compress(block, 0)
                blockLength = 0
            }
        }
    }

    fun digest(): ByteArray {
        val bitLength = total * 8
        val tail = ByteArray(if (blockLength < 56) 64 else 128)
        block.copyInto(tail, 0, 0, blockLength)
        tail[blockLength] = 0x80.toByte()
        for (i in 0 until 8) tail[tail.size - 1 - i] = (bitLength ushr (8 * i)).toByte()
        compress(tail, 0)
        if (tail.size == 128) compress(tail, 64)
        return ByteArray(32) { (state[it / 4] ushr (24 - 8 * (it % 4))).toByte() }
    }

    private fun compress(bytes: ByteArray, base: Int) {
        val w = IntArray(64)
        for (i in 0 until 16) {
            val o = base + i * 4
            w[i] = ((bytes[o].toInt() and 0xFF) shl 24) or ((bytes[o + 1].toInt() and 0xFF) shl 16) or
                ((bytes[o + 2].toInt() and 0xFF) shl 8) or (bytes[o + 3].toInt() and 0xFF)
        }
        for (i in 16 until 64) {
            val s0 = rotr(w[i - 15], 7) xor rotr(w[i - 15], 18) xor (w[i - 15] ushr 3)
            val s1 = rotr(w[i - 2], 17) xor rotr(w[i - 2], 19) xor (w[i - 2] ushr 10)
            w[i] = w[i - 16] + s0 + w[i - 7] + s1
        }
        var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
        var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
        for (i in 0 until 64) {
            val s1 = rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)
            val ch = (e and f) xor (e.inv() and g)
            val t1 = h + s1 + ch + K[i] + w[i]
            val s0 = rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)
            val maj = (a and b) xor (a and c) xor (b and c)
            val t2 = s0 + maj
            h = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2
        }
        state[0] += a; state[1] += b; state[2] += c; state[3] += d
        state[4] += e; state[5] += f; state[6] += g; state[7] += h
    }

    private fun rotr(x: Int, n: Int) = (x ushr n) or (x shl (32 - n))

    private companion object {
        val K = intArrayOf(
            0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(), 0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
            0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
            0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
            0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(), 0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
            0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
            0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(), 0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
            0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
            0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(), 0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
        )
    }
}

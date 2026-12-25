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
import platform.windows.PROCESS_INFORMATION
import platform.windows.STARTUPINFOW
import platform.windows.WCHARVar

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
    fun postJson(url: String, body: String): ByteArray? = request(url, "POST", body.encodeToByteArray())

    /** A GET of [url]; the body, or null when it could not be fetched (no network, a status other than 200). */
    fun get(url: String, accept: String? = null): ByteArray? = request(url, "GET", null, accept)

    /** A GET reporting [onProgress] as a percentage where the size is known, giving up when [isCancelled] says so. */
    fun get(url: String, onProgress: (Int) -> Unit, isCancelled: () -> Boolean): ByteArray? =
        request(url, "GET", null, null, onProgress, isCancelled)

    private fun request(
        url: String,
        method: String,
        body: ByteArray?,
        accept: String? = null,
        onProgress: ((Int) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null,
    ): ByteArray? {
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
                query(request, (19u or 0x20000000u), null, status.ptr, size.ptr, null)
                if (status.value != 200u) return@memScoped null
                val length = alloc<UIntVar>()
                val lengthSize = alloc<UIntVar>()
                lengthSize.value = 4u
                query(request, (5u or 0x20000000u), null, length.ptr, lengthSize.ptr, null)
                val expected = length.value.toLong()
                val out = ArrayList<ByteArray>()
                val buffer = allocArray<ByteVar>(65536)
                val got = alloc<UIntVar>()
                var total = 0L
                while (read(request, buffer, 65536u, got.ptr) != 0 && got.value > 0u) {
                    if (isCancelled?.invoke() == true) return@memScoped null
                    out += ByteArray(got.value.toInt()) { buffer[it] }
                    total += got.value.toLong()
                    if (total > MAX_BYTES) return@memScoped null
                    if (expected > 0) onProgress?.invoke(((total * 100) / expected).toInt().coerceIn(0, 100))
                }
                val all = ByteArray(total.toInt())
                var at = 0
                for (chunk in out) { chunk.copyInto(all, at); at += chunk.size }
                all
            } finally {
                if (request != null) close(request)
                if (connection != null) close(connection)
                close(session)
            }
        }
    }

    private const val MAX_BYTES = 200L * 1024 * 1024

    private fun hexBytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** True when [signature] (64 bytes, r then s) is the release key's ECDSA P-256 signature of the SHA-256 of [data]. */
    fun verify(data: ByteArray, signature: ByteArray, keyX: String = UpdateKey.X, keyY: String = UpdateKey.Y): Boolean {
        if (keyX.length != 64 || keyY.length != 64 || signature.size != 64) return false
        val open = GetProcAddress(bcrypt, "BCryptOpenAlgorithmProvider")!!.reinterpret<CFunction<(CPointer<COpaquePointerVar>?, COpaquePointer?, COpaquePointer?, UInt) -> Int>>()
        val import = GetProcAddress(bcrypt, "BCryptImportKeyPair")!!.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<COpaquePointerVar>?, CPointer<ByteVar>?, UInt, UInt) -> Int>>()
        val verifySignature = GetProcAddress(bcrypt, "BCryptVerifySignature")!!.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, CPointer<ByteVar>?, UInt, CPointer<ByteVar>?, UInt, UInt) -> Int>>()
        val destroyKey = GetProcAddress(bcrypt, "BCryptDestroyKey")!!.reinterpret<CFunction<(COpaquePointer?) -> Int>>()
        val closeProvider = GetProcAddress(bcrypt, "BCryptCloseAlgorithmProvider")!!.reinterpret<CFunction<(COpaquePointer?, UInt) -> Int>>()
        val hash = Sha256.digest(data)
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

    /** Writes [bytes] to [path]; false when it could not be written, never an exception out of an update. */
    private fun write(path: String, bytes: ByteArray): Boolean = try {
        SystemFileSystem.sink(Path(path)).buffered().use { it.write(bytes) }
        SystemFileSystem.metadataOrNull(Path(path))?.size == bytes.size.toLong()
    } catch (_: Exception) {
        false
    }

    /** Removes what an update left beside the program: the old copy of itself. Call when the program starts. */
    fun cleanUp() {
        if (InstallChannelWindows.isPackaged) return
        val exe = programPath()
        DeleteFileW("$exe.old")
        DeleteFileW("$exe.new")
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
            if (ok) { CloseHandle(info.hProcess); CloseHandle(info.hThread) }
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
    ): String? {
        if (!UpdateKey.present) return reason(language, "missing")
        return when (InstallChannelWindows.channel) {
            io.github.omegadestroyer.pairfree.shell.InstallChannel.MICROSOFT_STORE -> reason(language, "store")
            io.github.omegadestroyer.pairfree.shell.InstallChannel.GITHUB_ALL_USERS ->
                installWithSetup(release, language, onProgress, isCancelled)
            io.github.omegadestroyer.pairfree.shell.InstallChannel.GITHUB_PER_USER -> {
                val programUrl = release.programUrl ?: return reason(language, "missing")
                val signatureUrl = release.signatureUrl ?: return reason(language, "missing")
                val program = get(programUrl, { onProgress(it * 8 / 10) }, isCancelled)
                    ?: return reason(language, if (isCancelled()) "cancelled" else "download")
                val signature = get(signatureUrl) ?: return reason(language, "download")
                if (isCancelled()) return reason(language, "cancelled")
                if (!verify(program, signature)) return reason(language, "signature")
                if (isCancelled()) return reason(language, "cancelled")
                onProgress(90)
                val exe = programPath()
                val fresh = "$exe.new"
                val old = "$exe.old"
                if (!write(fresh, program)) {
                    DeleteFileW(fresh)
                    return reason(language, "write")
                }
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
                onProgress(100)
                if (!startProgram(exe)) {
                    // The new copy did not open: put this copy back and keep running it.
                    DeleteFileW(fresh)
                    MoveFileExW(exe, fresh, 1u)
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
    ): String? {
        val setupUrl = release.setupUrl ?: return reason(language, "missing")
        val signatureUrl = release.setupSignatureUrl ?: return reason(language, "missing")
        val setup = get(setupUrl, { onProgress(it * 8 / 10) }, isCancelled)
            ?: return reason(language, if (isCancelled()) "cancelled" else "download")
        val signature = get(signatureUrl) ?: return reason(language, "download")
        if (isCancelled()) return reason(language, "cancelled")
        if (!verify(setup, signature)) return reason(language, "signature")
        if (isCancelled()) return reason(language, "cancelled")
        onProgress(90)
        val temp = memScoped {
            val buffer = allocArray<WCHARVar>(1024)
            val n = GetEnvironmentVariableW("TEMP", buffer, 1024u)
            if (n == 0u) null else buffer.toKString()
        } ?: return reason(language, "write")
        val path = "$temp\\sonin-v${release.version}-setup.exe"
        if (!write(path, setup)) return reason(language, "write")
        onProgress(100)
        val launched = memScoped {
            // No /SUPPRESSMSGBOXES: a silent update that is blocked (scope, a running copy) must say
            // why instead of vanishing, and the installer relaunches this copy when it cannot proceed.
            val result = ShellExecuteW(
                null,
                "open",
                path,
                "/ALLUSERS /SILENT /NORESTART /CLOSEAPPLICATIONS /SONINRELAUNCH",
                temp,
                SW_SHOWNORMAL,
            )
            (result?.rawValue?.toLong() ?: 0L) > 32L
        }
        return if (launched) null else reason(language, "installer")
    }

    /** Starts [exe] as the restarted copy; false when Windows would not start it. */
    private fun startProgram(exe: String): Boolean = memScoped {
        val startup = alloc<STARTUPINFOW>()
        startup.cb = sizeOf<STARTUPINFOW>().convert()
        val info = alloc<PROCESS_INFORMATION>()
        val ok = CreateProcessW(exe, "\"$exe\" --restarted".wcstr.ptr, null, null, 0, 0u, null, null, startup.ptr, info.ptr) != 0
        if (ok) {
            CloseHandle(info.hProcess)
            CloseHandle(info.hThread)
        }
        ok
    }
}

/** Removes what an update left beside the program (its old copy). Called when the program starts; after an update the old copy needs a moment to end. */
/** True when this copy renamed itself from the pre-rename file name and started the renamed program; this copy then ends. */
fun migrateProgramName(): Boolean = SelfUpdate.migrateProgramName()

/** Moves a pre-rename start-with-Windows entry to the Sonin name and file, when it starts this program. */
fun migrateAutoStart() = AutoStart.migrate(SelfUpdate.programPath())

fun afterUpdateCleanUp(restarted: Boolean) {
    if (restarted) platform.windows.Sleep(1500u)
    SelfUpdate.cleanUp()
}

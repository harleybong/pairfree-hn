@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.windows

import io.github.omegadestroyer.pairfree.ui.NotifyAction
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import platform.windows.CoCreateInstance
import platform.windows.CoInitializeEx
import platform.windows.GetEnvironmentVariableW
import platform.windows.GetProcAddress
import platform.windows.LoadLibraryW
import platform.windows.WCHARVar

/**
 * Sonin's own Windows toast: the preview's notification under Sonin's name and
 * icon, never a generic identity, with its action buttons (change profile,
 * open Sonin). A desktop program gets that from an AppUserModelID declared on
 * a Start Menu shortcut and set on the process, plus the WinRT toast API,
 * called here by slot like the rest of the Windows code. Any step failing
 * returns false and the caller falls back to the tray balloon, so a notice is
 * never lost because the toast could not be made.
 *
 * The action press comes back through the toast's Activated event while this
 * copy runs; a toast pressed after the program ended is not claimed.
 */
internal object SoninToast {
    /** The identity the installer also declares on the Sonin shortcut. */
    const val APP_USER_MODEL_ID = "HarleyNascimento.Sonin"

    private const val CLSID_SHELL_LINK = "00021401-0000-0000-C000-000000000046"
    private const val IID_SHELL_LINK_W = "000214F9-0000-0000-C000-000000000046"
    private const val IID_PERSIST_FILE = "0000010B-0000-0000-C000-000000000046"
    private const val IID_PROPERTY_STORE = "886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99"

    /** PKEY_AppUserModel_ID: {[UUID_PLACEHOLDER_1]}, 5. */
    private const val PKEY_APP_USER_MODEL_ID = "9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3"

    private const val IID_XML_DOCUMENT_IO = "6CD0E74E-EE65-4489-9EBF-CA43E87BA637"
    private const val IID_TOAST_FACTORY = "04124B20-82C6-4229-B109-FD9ED4662B53"
    private const val IID_TOAST_MANAGER_STATICS = "50AC103F-D235-4598-BBEF-98FE4D1A3AD4"

    /**
     * TypedEventHandler<ToastNotification, IInspectable>, the delegate the
     * Activated event takes, by the WinRT parameterized-interface formula.
     */
    private const val IID_ACTIVATED_HANDLER = "3A2299F5-6BF6-5719-AE9E-5AB1AA952893"

    private var identityReady = false

    /** Toasts still able to be pressed, with their callbacks kept alive beside them. */
    private val live = mutableListOf<Pair<Com, ComCallback>>()

    private fun env(name: String): String? = memScoped {
        val buffer = allocArray<WCHARVar>(1024)
        val n = GetEnvironmentVariableW(name, buffer, 1024u)
        if (n == 0u || n >= 1024u) null else buffer.toKString()
    }

    /**
     * Declares Sonin's identity: the process AppUserModelID, and the Start Menu
     * shortcut carrying the same id, which is what Windows reads the toast's
     * name and icon from. An existing shortcut keeps its target; only the id
     * is set on it. A portable copy with no shortcut gets one, since without
     * it Windows would show the toast under a generic name or not at all.
     */
    /** A Microsoft Store package already carries the toast identity Windows reads from the manifest. */
    fun usePackageIdentity(): Boolean {
        identityReady = true
        return true
    }

    fun ensureIdentity(programPath: String): Boolean {
        if (identityReady) return true
        val setId = GetProcAddress(LoadLibraryW("shell32.dll"), "SetCurrentProcessExplicitAppUserModelID")
            ?.reinterpret<CFunction<(CPointer<WCHARVar>?) -> Int>>()
        if (setId == null || memScoped { setId(APP_USER_MODEL_ID.wcstr.ptr) } != 0) return false
        val appData = env("APPDATA") ?: return false
        val programData = env("ProgramData")
        val rootLink = "$appData\\Microsoft\\Windows\\Start Menu\\Programs\\Sonin.lnk"
        val candidates = listOfNotNull(
            "$appData\\Microsoft\\Windows\\Start Menu\\Programs\\Sonin\\Sonin.lnk",
            programData?.let { "$it\\Microsoft\\Windows\\Start Menu\\Programs\\Sonin\\Sonin.lnk" },
            rootLink,
        ).filter { SystemFileSystem.exists(Path(it)) }
        // The installer's shortcut for this very copy carries the identity; no second Sonin appears
        // beside it. A root shortcut left by a portable copy is retargeted to the copy running now.
        // When only another copy's shortcut exists, it is left alone and no duplicate is made: the
        // toast still reads Sonin's name and icon from it.
        val own = candidates.firstOrNull { shortcutTarget(it)?.equals(programPath, ignoreCase = true) == true }
        identityReady = when {
            own != null -> writeShortcut(own, programPath, retarget = false)
            SystemFileSystem.exists(Path(rootLink)) -> writeShortcut(rootLink, programPath, retarget = true)
            candidates.isEmpty() -> writeShortcut(rootLink, programPath, retarget = true)
            else -> true
        }
        return identityReady
    }

    /** Where a shortcut points, or null when it cannot be read. */
    private fun shortcutTarget(linkPath: String): String? = memScoped {
        CoInitializeEx(null, 2u /* COINIT_APARTMENTTHREADED */)
        val created = alloc<COpaquePointerVar>()
        val hr = comGuid(CLSID_SHELL_LINK).usePinned { clsid ->
            comGuid(IID_SHELL_LINK_W).usePinned { iid ->
                CoCreateInstance(clsid.addressOf(0).reinterpret(), null, 1u, iid.addressOf(0).reinterpret(), created.ptr)
            }
        }
        val link = created.value
        if (hr != 0 || link == null) return@memScoped null
        try {
            val file = comQuery(link, IID_PERSIST_FILE) ?: return@memScoped null
            try {
                if (comSlot(file, 5).reinterpret<CFunction<(Com?, CPointer<WCHARVar>?, UInt) -> Int>>()(file, linkPath.wcstr.ptr, 0u) != 0) {
                    return@memScoped null
                }
            } finally {
                comRelease(file)
            }
            // IShellLinkW GetPath is slot 3.
            val buffer = allocArray<WCHARVar>(1024)
            val ok = comSlot(link, 3).reinterpret<CFunction<(Com?, CPointer<WCHARVar>?, Int, COpaquePointerVar?, UInt) -> Int>>()(
                link, buffer, 1024, null, 0u,
            ) == 0
            if (ok) buffer.toKString().takeIf(String::isNotEmpty) else null
        } finally {
            comRelease(link)
        }
    }

    private fun writeShortcut(linkPath: String, programPath: String, retarget: Boolean): Boolean = memScoped {
        CoInitializeEx(null, 2u /* COINIT_APARTMENTTHREADED */)
        val created = alloc<COpaquePointerVar>()
        val hr = comGuid(CLSID_SHELL_LINK).usePinned { clsid ->
            comGuid(IID_SHELL_LINK_W).usePinned { iid ->
                CoCreateInstance(clsid.addressOf(0).reinterpret(), null, 1u, iid.addressOf(0).reinterpret(), created.ptr)
            }
        }
        val link = created.value
        if (hr != 0 || link == null) return@memScoped false
        try {
            val file = comQuery(link, IID_PERSIST_FILE) ?: return@memScoped false
            try {
                val exists = SystemFileSystem.exists(Path(linkPath))
                if (exists && !retarget) {
                    // IPersistFile Load is slot 5; the shortcut keeps its own target and icon.
                    val loaded = comSlot(file, 5).reinterpret<CFunction<(Com?, CPointer<WCHARVar>?, UInt) -> Int>>()(file, linkPath.wcstr.ptr, 0u)
                    if (loaded != 0) return@memScoped false
                } else {
                    val folder = programPath.substringBeforeLast('\\', ".")
                    // IShellLinkW: SetPath 20, SetWorkingDirectory 9, SetDescription 7, SetIconLocation 17.
                    comSlot(link, 20).reinterpret<CFunction<(Com?, CPointer<WCHARVar>?) -> Int>>()(link, programPath.wcstr.ptr)
                    comSlot(link, 9).reinterpret<CFunction<(Com?, CPointer<WCHARVar>?) -> Int>>()(link, folder.wcstr.ptr)
                    comSlot(link, 7).reinterpret<CFunction<(Com?, CPointer<WCHARVar>?) -> Int>>()(link, "Sonin".wcstr.ptr)
                    comSlot(link, 17).reinterpret<CFunction<(Com?, CPointer<WCHARVar>?, Int) -> Int>>()(link, programPath.wcstr.ptr, 0)
                }
                val store = comQuery(link, IID_PROPERTY_STORE) ?: return@memScoped false
                try {
                    // PROPERTYKEY (guid, pid) and a PROPVARIANT holding the id as VT_LPWSTR (31).
                    val key = allocArray<ByteVar>(24)
                    comGuid(PKEY_APP_USER_MODEL_ID).forEachIndexed { i, b -> key[i] = b }
                    key.reinterpret<IntVar>()[4] = 5
                    val variant = allocArray<ByteVar>(24)
                    variant.reinterpret<UShortVar>()[0] = 31u
                    variant.reinterpret<COpaquePointerVar>()[1] = APP_USER_MODEL_ID.wcstr.ptr
                    // IPropertyStore: SetValue 6, Commit 7.
                    val set = comSlot(store, 6).reinterpret<CFunction<(Com?, CPointer<ByteVar>?, CPointer<ByteVar>?) -> Int>>()(store, key, variant)
                    if (set != 0) return@memScoped false
                    comSlot(store, 7).reinterpret<CFunction<(Com?) -> Int>>()(store)
                } finally {
                    comRelease(store)
                }
                // IPersistFile Save is slot 6.
                comSlot(file, 6).reinterpret<CFunction<(Com?, CPointer<WCHARVar>?, Int) -> Int>>()(file, linkPath.wcstr.ptr, 1) == 0
            } finally {
                comRelease(file)
            }
        } finally {
            comRelease(link)
        }
    }

    private fun escape(text: String): String = buildString {
        for (c in text) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(c)
        }
    }

    /**
     * Shows the toast; false when Windows would not make it, so the caller can
     * use the tray balloon instead. Pressing the toast itself runs [onOpen];
     * each action button runs its own. Actions run through [onUi].
     */
    fun show(title: String, body: String, actions: List<NotifyAction>, onOpen: () -> Unit, onUi: (() -> Unit) -> Unit): Boolean {
        if (!identityReady) return false
        val lines = body.split('\n').filter { it.isNotBlank() }
        val xml = buildString {
            append("<toast launch=\"open\" activationType=\"foreground\"><visual><binding template=\"ToastGeneric\">")
            append("<text>").append(escape(title)).append("</text>")
            for (line in lines) append("<text>").append(escape(line)).append("</text>")
            append("</binding></visual>")
            if (actions.isNotEmpty()) {
                append("<actions>")
                actions.forEachIndexed { i, action ->
                    append("<action content=\"").append(escape(action.label))
                        .append("\" arguments=\"a").append(i).append("\" activationType=\"foreground\"/>")
                }
                append("</actions>")
            }
            append("</toast>")
        }
        val manager = WinRt.factory("Windows.UI.Notifications.ToastNotificationManager", IID_TOAST_MANAGER_STATICS) ?: return false
        val factory = WinRt.factory("Windows.UI.Notifications.ToastNotification", IID_TOAST_FACTORY)
        val document = WinRt.create("Windows.Data.Xml.Dom.XmlDocument")
        if (factory == null || document == null) {
            comRelease(manager); comRelease(factory); comRelease(document)
            return false
        }
        var toast: Com? = null
        var notifier: Com? = null
        try {
            val io = comQuery(document, IID_XML_DOCUMENT_IO) ?: return false
            val xmlString = WinRt.hstring(xml)
            // IXmlDocumentIO LoadXml is slot 6.
            val loaded = comSlot(io, 6).reinterpret<CFunction<(Com?, kotlinx.cinterop.COpaquePointer?) -> Int>>()(io, xmlString)
            WinRt.free(xmlString)
            comRelease(io)
            if (loaded != 0) return false
            // IToastNotificationFactory CreateToastNotification is slot 6.
            toast = memScoped {
                val out = alloc<COpaquePointerVar>()
                val hr = comSlot(factory, 6).reinterpret<CFunction<(Com?, Com?, CPointer<COpaquePointerVar>?) -> Int>>()(factory, document, out.ptr)
                if (hr == 0) out.value else null
            } ?: return false
            // IToastNotificationManagerStatics CreateToastNotifierWithId is slot 7.
            val idString = WinRt.hstring(APP_USER_MODEL_ID)
            notifier = memScoped {
                val out = alloc<COpaquePointerVar>()
                val hr = comSlot(manager, 7).reinterpret<CFunction<(Com?, kotlinx.cinterop.COpaquePointer?, CPointer<COpaquePointerVar>?) -> Int>>()(manager, idString, out.ptr)
                if (hr == 0) out.value else null
            }
            WinRt.free(idString)
            if (notifier == null) return false
            val callback = ComCallback(IID_ACTIVATED_HANDLER) { _, args ->
                // IToastActivatedEventArgs Arguments is its first property, slot 6.
                val arguments = args?.let { runCatching { WinRt.string(it, 6) }.getOrDefault("") } ?: ""
                val index = arguments.removePrefix("a").toIntOrNull()
                onUi {
                    when {
                        arguments == "open" || index == null -> onOpen()
                        index in actions.indices -> actions[index].run()
                        else -> onOpen()
                    }
                }
            }
            // IToastNotification add_Activated is slot 6, with the registration token after it.
            memScoped {
                val token = alloc<LongVar>()
                comSlot(toast, 6).reinterpret<CFunction<(Com?, kotlinx.cinterop.COpaquePointer?, CPointer<LongVar>?) -> Int>>()(toast, callback.pointer, token.ptr)
            }
            // IToastNotifier Show is slot 6.
            val shown = comSlot(notifier, 6).reinterpret<CFunction<(Com?, Com?) -> Int>>()(notifier, toast)
            if (shown != 0) return false
            live += toast to callback
            toast = null
            while (live.size > 8) comRelease(live.removeAt(0).first)
            return true
        } finally {
            comRelease(toast)
            comRelease(notifier)
            comRelease(document)
            comRelease(factory)
            comRelease(manager)
        }
    }
}

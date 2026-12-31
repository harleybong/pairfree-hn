package io.github.omegadestroyer.pairfree.shell

import io.github.omegadestroyer.pairfree.eq.TextStore
import kotlin.random.Random
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString

/** What the window does when its close button is pressed: goes to the tray, or the program ends. Asked the first time (the setting is null until then). */
enum class CloseAction { TRAY, EXIT }

/**
 * The desktop apps' settings: one readable file (`Sonin.toml`; `PairFree.toml` before the rename, migrated on first start). `[app]` holds the choices the settings
 * screen offers, `[window]` where the window was, and `[store]` the texts the shared code keeps (the equalizer's saved profiles
 * and last settings, as the TextStore says), so a setting can be read and changed with a text editor. The file is rewritten as a
 * whole, beside itself and then renamed over the old one, so a crash cannot leave half of it. A file that cannot be read starts
 * empty and keeps the unreadable one as `.bad`, so a hand edit is never lost; a file that cannot be written is reported by
 * [writeError] and the settings go on in memory.
 */
class DesktopSettings(private val path: Path, private val header: String = DEFAULT_HEADER) : TextStore {
    // The window thread saves bounds and choices while the connection
    // threads write the store texts (battery history, profiles, the game
    // rule): every read and write of the document goes through this lock,
    // and the file is written whole under it, so two saves cannot interleave
    // into a torn file or lose each other's change.
    private val lock = PlatformLock()
    private val readNotes = mutableListOf<String>()
    private var doc: TomlDocument = load()
    private var writeCounter = 0

    /**
     * How many times the document has changed this run. A cache keyed on kept texts (the game
     * rules) reads this instead of re-reading and re-parsing them on every poll.
     */
    @kotlin.concurrent.Volatile
    var storeRevision: Int = 0
        private set
    private var writeErrorValue: String? = null

    init {
        // One-time Studio to Sonin migration (the rename), as on Android: the old default or no
        // stored choice lands on Sonin once; any other look is kept and Studio can be chosen back.
        if (doc["app", "sonin_look_migrated"] != "true") {
            val current = doc["app", "look"]
            if (current == null || current == "studio") doc.set("app", "look", "sonin")
            doc.setBoolean("app", "sonin_look_migrated", true)
            lock.withLock { save() }
        }
    }

    /** Why the last write failed, or null. The shell shows it once and offers the user's own folder. */
    var writeError: String?
        get() = lock.withLock { writeErrorValue }
        private set(value) = lock.withLock { writeErrorValue = value }

    /** Lines of the file that were not understood when it was read. */
    val notes: List<String> get() = lock.withLock { readNotes.toList() }

    private fun load(): TomlDocument {
        if (!SystemFileSystem.exists(path)) return TomlDocument()
        val text = try {
            SystemFileSystem.source(path).buffered().use { it.readString() }
        } catch (e: Exception) {
            return TomlDocument()
        }
        val document = TomlDocument.parse(text.removePrefix("﻿"), readNotes)
        // Nothing at all was understood in a file that holds text: keep it aside rather than write over it.
        if (text.isNotBlank() && document.keys("app").isEmpty() && document.keys("window").isEmpty() && document.keys("store").isEmpty()) {
            try {
                SystemFileSystem.atomicMove(path, Path(path.toString() + ".bad"))
            } catch (_: Exception) {
            }
        }
        return document
    }

    /** Writes the whole document beside itself and renames it over. The caller holds [lock]. */
    private fun save() {
        storeRevision++
        // A name of this write's own: two saves (or a second copy of the
        // program) never write into the same temporary file, and the rename
        // over the settings is atomic, so a crash leaves the old file whole.
        val temp = Path(path.toString() + ".tmp." + (++writeCounter) + "." + Random.nextInt(1_000_000_000))
        try {
            SystemFileSystem.sink(temp).buffered().use { it.writeString(doc.write(header)) }
            SystemFileSystem.atomicMove(temp, path)
            writeErrorValue = null
        } catch (e: Exception) {
            writeErrorValue = e.message ?: "could not write the settings file"
            try {
                SystemFileSystem.delete(temp)
            } catch (_: Exception) {
            }
        }
    }

    override fun get(key: String): String? = lock.withLock { doc["store", key] }

    override fun put(key: String, value: String) {
        lock.withLock {
            doc.set("store", key, value)
            save()
        }
    }

    /** The language tag ("en", "pt-BR"), or null for the computer's own. */
    var language: String?
        get() = lock.withLock { doc["app", "language"]?.takeIf { it.isNotBlank() && it != "system" } }
        set(value) = change { it.set("app", "language", value ?: "system") }

    /** The address of the earbuds shown last, opened again the next time they are there. */
    var lastDevice: String?
        get() = lock.withLock { doc["app", "last_device"]?.takeIf { it.isNotBlank() } }
        set(value) = change { if (value == null) it.remove("app", "last_device") else it.set("app", "last_device", value) }

    /** The look's id ("sonin", "sonin-oled", "studio", "studio-light", "material-you", "sketchbook"). */
    var look: String
        get() = lock.withLock { doc["app", "look"] ?: "sonin" }
        set(value) = change { it.set("app", "look", value) }

    /** The classic PC layout instead of the new one; the new layout is the default. */
    var layoutClassic: Boolean
        get() = lock.withLock { doc["app", "layout"] == "classic" }
        set(value) = change { it.set("app", "layout", if (value) "classic" else "new") }

    /** Light or dark forced by the theme button; null follows the computer. */
    var nightOverride: Boolean?
        get() = lock.withLock { doc["app", "night"]?.let { it == "true" } }
        set(value) = change { if (value == null) it.remove("app", "night") else it.setBoolean("app", "night", value) }

    var closeAction: CloseAction?
        get() = lock.withLock { doc["app", "close"]?.let { v -> CloseAction.entries.firstOrNull { it.name.equals(v, ignoreCase = true) } } }
        set(value) = change { if (value == null) it.remove("app", "close") else it.set("app", "close", value.name.lowercase()) }

    /** Whether the window goes to the tray when minimised, instead of the taskbar. */
    var minimizeToTray: Boolean
        get() = lock.withLock { doc["app", "minimize_to_tray"] == "true" }
        set(value) = change { it.setBoolean("app", "minimize_to_tray", value) }

    /** Whether the tray carries the one combined battery icon. On unless turned off in Settings. */
    var trayBatteryIcon: Boolean
        get() = lock.withLock { doc["app", "tray_battery_icon"] != "false" }
        set(value) = change { it.setBoolean("app", "tray_battery_icon", value) }

    /** Whether the local handoff server listens for the phone asking for the QCY control channel. */
    var handoffEnabled: Boolean
        get() = lock.withLock { doc["app", "handoff"] == "true" }
        set(value) = change { it.setBoolean("app", "handoff", value) }

    var startMinimized: Boolean
        get() = lock.withLock { doc["app", "start_minimized"] == "true" }
        set(value) = change { it.setBoolean("app", "start_minimized", value) }

    /** Whether the one tray notice about releasing the QCY control on hiding to the tray has been shown. */
    var qcyTrayNoticeShown: Boolean
        get() = lock.withLock { doc["app", "qcy_tray_notice_shown"] == "true" }
        set(value) = change { it.setBoolean("app", "qcy_tray_notice_shown", value) }

    /** Whether to look for a newer release on GitHub; null until the user was asked (first run). */
    var checkForUpdates: Boolean?
        get() = lock.withLock { doc["app", "check_for_updates"]?.let { it == "true" } }
        set(value) = change { if (value == null) it.remove("app", "check_for_updates") else it.setBoolean("app", "check_for_updates", value) }

    /** The window's place and size in pixels: x, y, width, height; null before it was ever moved. */
    var windowBounds: List<Int>?
        get() = lock.withLock {
            listOf("x", "y", "width", "height").map { doc["window", it]?.toIntOrNull() ?: return@withLock null }
        }
        set(value) = change { d ->
            listOf("x", "y", "width", "height").forEachIndexed { i, k ->
                if (value == null) d.remove("window", k) else d.setNumber("window", k, value[i].toLong())
            }
        }

    private fun change(edit: (TomlDocument) -> Unit) {
        lock.withLock {
            edit(doc)
            save()
        }
    }

    /**
     * Whether the tray notice about releasing the QCY control has been shown
     * for the earbuds at [address]: dismissing it for one pair does not
     * silence it for another. The old whole-app flag still counts, so a user
     * who was already told is not told again for every pair they own.
     */
    fun qcyTrayNoticeShownFor(address: String): Boolean = lock.withLock {
        doc["app", "qcy_tray_notice_shown"] == "true" ||
            doc["store", qcyNoticeKey(address)] == "1"
    }

    /** Remembers the QCY tray notice as shown for the earbuds at [address] alone. */
    fun markQcyTrayNoticeShown(address: String) {
        lock.withLock {
            doc.set("store", qcyNoticeKey(address), "1")
            save()
        }
    }

    private fun qcyNoticeKey(address: String) = "qcy_tray_notice_" + address.lowercase()

    companion object {
        const val FILE_NAME = "Sonin.toml"
        const val LEGACY_FILE_NAME = "PairFree.toml"

        const val DEFAULT_HEADER = "Sonin's settings. You may edit this file while Sonin is closed; Sonin writes it whole, so comments are not kept.\n" +
            "[app]: language (a tag such as en or pt-BR, or system), look (sonin, sonin-oled, studio, studio-light, material-you, sketchbook), layout (new, classic),\n" +
            "close (tray, exit; asked the first time), minimize_to_tray (true: the minimise button goes to the tray, false: to the taskbar), start_minimized, check_for_updates,\n" +
            "qcy_tray_notice_shown (the tray notice about releasing the QCY control has been shown), tray_battery_icon (the one combined tray battery icon; false turns it off),\n" +
            "handoff (the local server the phone asks to release the QCY control channel; its code and paired phone live in [store]).\n" +
            "[store]: texts Sonin keeps for its equalizer; delete a line to forget it."
    }
}

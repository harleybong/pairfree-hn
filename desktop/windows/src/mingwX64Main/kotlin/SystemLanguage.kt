@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.windows

import io.github.omegadestroyer.pairfree.shell.DesktopStrings
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.WCHARVar

/**
 * The computer's own language, as a tag Sonin has text for. Windows reports a
 * full locale such as `pt-PT` or `es-MX`; only some regional tables are built
 * in (`pt-BR`, `zh-CN`), so the language prefix decides when the exact tag is
 * not there: every Portuguese Windows gets the Portuguese text instead of
 * falling back to English, and likewise for the other built-in languages.
 */
fun systemLanguageTag(): String? = memScoped {
    val proc = GetProcAddress(GetModuleHandleW("kernel32.dll"), "GetUserDefaultLocaleName")
        ?.reinterpret<CFunction<(CPointer<WCHARVar>?, Int) -> Int>>()
    val buffer = allocArray<WCHARVar>(85) // LOCALE_NAME_MAX_LENGTH
    val written = proc?.invoke(buffer, 85) ?: 0
    val raw = if (written > 1) buffer.toKString() else null
    normalizeLanguageTag(raw)
}

/** [raw] as a built-in tag: the exact tag, else the built-in tag with the same language prefix, else null. */
internal fun normalizeLanguageTag(raw: String?): String? {
    val tag = raw?.trim()?.replace('_', '-')?.substringBefore('.')?.substringBefore('@')
        ?.takeIf { it.isNotEmpty() && !it.equals("C", true) && !it.equals("POSIX", true) } ?: return null
    val languages = DesktopStrings.languages
    languages.firstOrNull { it.equals(tag, ignoreCase = true) }?.let { return it }
    val prefix = tag.substringBefore('-')
    return languages.firstOrNull { it.substringBefore('-').equals(prefix, ignoreCase = true) }
}

/** The language in use: the user's choice, or the computer's own when they chose the system. */
fun effectiveLanguageTag(chosen: String?): String = chosen ?: systemLanguageTag() ?: "en"

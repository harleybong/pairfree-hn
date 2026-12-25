@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.linux

import io.github.omegadestroyer.pairfree.shell.DesktopStrings
import kotlinx.cinterop.toKString
import platform.posix.getenv

/**
 * The computer's own language, as a tag Sonin has text for, from the locale
 * environment in the usual order (`LANGUAGE` is a colon list of preferences,
 * then `LC_ALL`, `LC_MESSAGES`, `LANG`). A full locale such as `pt_PT.UTF-8`
 * or `es_MX` decides by its language prefix when the exact regional table is
 * not built in (`pt-BR`, `zh-CN` are), so a Portuguese desktop gets the
 * Portuguese text instead of falling back to English.
 */
fun systemLanguageTag(): String? {
    fun env(name: String) = getenv(name)?.toKString()?.takeIf(String::isNotBlank)
    val candidates = buildList {
        env("LANGUAGE")?.split(':')?.let { addAll(it) }
        env("LC_ALL")?.let { add(it) }
        env("LC_MESSAGES")?.let { add(it) }
        env("LANG")?.let { add(it) }
    }
    return candidates.firstNotNullOfOrNull { normalizeLanguageTag(it) }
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

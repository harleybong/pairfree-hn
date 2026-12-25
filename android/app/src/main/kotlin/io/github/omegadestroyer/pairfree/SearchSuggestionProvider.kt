package io.github.omegadestroyer.pairfree

import android.app.SearchManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.BaseColumns
import java.text.Normalizer

/**
 * The one Sonin result for system global search (Samsung Finder and the Android Quick
 * Search Box), the way multi-name apps appear under their function names without extra
 * launcher entries: searchable.xml opts in with includeInGlobalSearch and the system
 * asks this provider, which answers "Sonin" for the function and legacy names in the
 * app's three languages. Static data only; nothing about the user or their earbuds.
 */
class SearchSuggestionProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val cursor = MatrixCursor(COLUMNS)
        val query = selectionArgs?.firstOrNull()
            ?: uri.lastPathSegment?.takeUnless { it == SearchManager.SUGGEST_URI_PATH_QUERY }
            ?: return cursor
        if (!matches(query)) return cursor
        val context = context ?: return cursor
        cursor.addRow(
            arrayOf<Any>(
                1,
                context.getString(R.string.app_name),
                context.getString(R.string.search_suggestion_description),
                "android.resource://${context.packageName}/${R.mipmap.ic_launcher}",
                Intent.ACTION_SEARCH,
                "sonin://search",
                context.getString(R.string.app_name),
                "sonin",
            ),
        )
        return cursor
    }

    override fun getType(uri: Uri): String = SearchManager.SUGGEST_MIME_TYPE
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        private val COLUMNS = arrayOf(
            BaseColumns._ID,
            SearchManager.SUGGEST_COLUMN_TEXT_1,
            SearchManager.SUGGEST_COLUMN_TEXT_2,
            SearchManager.SUGGEST_COLUMN_ICON_1,
            SearchManager.SUGGEST_COLUMN_INTENT_ACTION,
            SearchManager.SUGGEST_COLUMN_INTENT_DATA,
            SearchManager.SUGGEST_COLUMN_QUERY,
            SearchManager.SUGGEST_COLUMN_SHORTCUT_ID,
        )

        /** Every name that should find Sonin, normalized the same way as the query. */
        private val NAMES = listOf(
            "sonin", "pairfree", "pair free",
            "fones", "fone", "fones bluetooth", "fone bluetooth", "bluetooth",
            "earbuds", "earbud", "bluetooth earbuds", "headphones", "headphone",
            "auriculares", "auricular", "auriculares bluetooth",
            "anc", "cancelamento de ruido", "noise cancelling", "cancelacion de ruido",
        )

        internal fun matches(rawQuery: String): Boolean {
            val query = normalize(rawQuery)
            if (query.isEmpty()) return false
            return NAMES.any { name ->
                name.startsWith(query) || query.startsWith(name) ||
                    name.split(' ').any { it.startsWith(query) }
            }
        }

        private val MARKS = Regex("\\p{Mn}+")
        private val NON_WORD = Regex("[^a-z0-9]+")

        private fun normalize(value: String): String =
            Normalizer.normalize(value.lowercase().trim(), Normalizer.Form.NFD)
                .replace(MARKS, "")
                .replace(NON_WORD, " ")
                .trim()
    }
}

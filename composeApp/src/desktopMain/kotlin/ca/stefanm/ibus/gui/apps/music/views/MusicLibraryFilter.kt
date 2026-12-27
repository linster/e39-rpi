package ca.stefanm.ibus.gui.apps.music.views

import java.text.Normalizer

/** One starting-letter jump target for the Music Library `A-Z` toolbar (#216). */
internal data class AlphabetJumpBucket(
    val letter: String,
    val firstRowIndex: Int,
    val count: Int,
) {
    fun menuLabel(): String = "$letter ($count)"
}

/**
 * Pure filtering and `A-Z` alphabet bucketing helpers for `MusicLibraryScreen`
 * (`Artists` and `Albums` views) (#216).
 */
internal object MusicLibraryFilter {

    /**
     * Case-insensitive substring filter over [rows]. Preserves existing order and returns a
     * single [LibraryRow.Info] placeholder when no entries match a non-blank [query].
     */
    fun filterRows(rows: List<LibraryRow>, query: String): List<LibraryRow> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return rows
        val needle = trimmed.lowercase()
        val matched = rows.filter { row ->
            row !is LibraryRow.Info && row.label.lowercase().contains(needle)
        }
        return matched.ifEmpty {
            listOf(LibraryRow.Info("No matches for \"$trimmed\""))
        }
    }

    /** Counts real (non-info) rows in [rows]. */
    fun countMatchRows(rows: List<LibraryRow>): Int =
        rows.count { it !is LibraryRow.Info }

    /**
     * Computes the normalized initial bucket (`"A"`..`"Z"` or `"#"`) for [label].
     * Strips diacritics so e.g. `"Édith Piaf"` groups cleanly under `"E"`.
     */
    fun initialBucket(label: String): String {
        val trimmed = label.trim()
        if (trimmed.isEmpty()) return "#"
        val normalized = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
        val firstChar = normalized.firstOrNull { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            ?: return "#"
        val upper = firstChar.uppercaseChar()
        return if (upper in 'A'..'Z') upper.toString() else "#"
    }

    /**
     * Groups selectable [rows] by their starting letter (`"#"`, `"A"`..`"Z"`), recording the
     * index of the first matching row in [rows] so the `A-Z` jump starts the list at that letter.
     */
    fun buildAlphabetBuckets(rows: List<LibraryRow>): List<AlphabetJumpBucket> {
        val firstIdxByLetter = linkedMapOf<String, Int>()
        val countByLetter = linkedMapOf<String, Int>()

        rows.forEachIndexed { index, row ->
            if (row is LibraryRow.Info) return@forEachIndexed
            val letter = initialBucket(row.label)
            firstIdxByLetter.putIfAbsent(letter, index)
            countByLetter[letter] = (countByLetter[letter] ?: 0) + 1
        }

        return firstIdxByLetter.keys
            .sortedWith(compareBy<String> { if (it == "#") 0 else 1 }.thenBy { it })
            .map { letter ->
                AlphabetJumpBucket(
                    letter = letter,
                    firstRowIndex = firstIdxByLetter.getValue(letter),
                    count = countByLetter.getValue(letter),
                )
            }
    }

    /** Header title including active search query & match count or active A-Z jump letter. */
    fun formatHeaderTitle(
        baseTitle: String,
        query: String,
        displayedRows: List<LibraryRow>,
        jumpLetter: String? = null,
    ): String {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            val count = countMatchRows(displayedRows)
            return "$baseTitle: \"$trimmed\" ($count)"
        }
        return if (!jumpLetter.isNullOrBlank()) "$baseTitle · $jumpLetter+" else baseTitle
    }
}

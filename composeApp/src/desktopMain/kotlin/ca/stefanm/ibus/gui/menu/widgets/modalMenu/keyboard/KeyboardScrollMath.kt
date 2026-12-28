package ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard

import kotlin.math.ceil

/**
 * Computes the minimum new scroll offset (in px) needed to keep the range
 * `[targetStart, targetEnd]` inside `[currentScroll, currentScroll + viewportSize]`
 * with `margin` px of breathing room on each side, clamped to `0..maxScroll`.
 *
 * - If the target is already within the inner safe zone, [currentScroll] is returned unchanged
 *   to avoid unnecessary scroll jitter.
 * - [margin] is automatically capped to half the remaining viewport space so narrow/short
 *   viewports never oscillate between opposite edges.
 */
internal fun computeScrollOffsetToKeepVisible(
    targetStart: Float,
    targetEnd: Float,
    currentScroll: Int,
    viewportSize: Int,
    maxScroll: Int,
    margin: Float,
): Int {
    if (viewportSize <= 0 || maxScroll <= 0) return 0
    val safeCurrent = currentScroll.coerceIn(0, maxScroll)
    val span = (targetEnd - targetStart).coerceAtLeast(0f)
    val effectiveMargin = margin
        .coerceAtLeast(0f)
        .coerceAtMost(((viewportSize - span) / 2f).coerceAtLeast(0f))

    val visibleStart = safeCurrent + effectiveMargin
    val visibleEnd = safeCurrent + viewportSize - effectiveMargin

    val desired = when {
        targetStart < visibleStart -> (targetStart - effectiveMargin).toInt()
        targetEnd > visibleEnd -> ceil(targetEnd + effectiveMargin - viewportSize).toInt()
        else -> safeCurrent
    }
    return desired.coerceIn(0, maxScroll)
}

/**
 * Moves a text cursor vertically by [lineDelta] (`-1` for up, `+1` for down) across
 * newline-delimited lines, preserving the column offset within the destination line.
 * Moving up from the first line clamps to `0`; moving down from the last line clamps to `text.length`.
 */
internal fun moveCursorVertically(
    text: String,
    cursorPosition: Int,
    lineDelta: Int,
): Int {
    val safeCursor = cursorPosition.coerceIn(0, text.length)
    if (lineDelta == 0) return safeCursor

    val currentLineStart = text.lastIndexOf('\n', startIndex = (safeCursor - 1).coerceAtLeast(0))
        .let { if (safeCursor == 0 || it < 0) 0 else it + 1 }
    val column = safeCursor - currentLineStart

    if (lineDelta < 0) {
        if (currentLineStart == 0) return 0
        val prevLineEnd = currentLineStart - 1 // index of '\n' ending previous line
        val prevLineStart = text.lastIndexOf('\n', startIndex = (prevLineEnd - 1).coerceAtLeast(0))
            .let { if (prevLineEnd == 0 || it < 0) 0 else it + 1 }
        val prevLineLength = prevLineEnd - prevLineStart
        return prevLineStart + column.coerceAtMost(prevLineLength)
    } else {
        val currentLineEnd = text.indexOf('\n', startIndex = safeCursor)
        if (currentLineEnd < 0) return text.length
        val nextLineStart = currentLineEnd + 1
        val nextLineEnd = text.indexOf('\n', startIndex = nextLineStart).let { if (it < 0) text.length else it }
        val nextLineLength = nextLineEnd - nextLineStart
        return nextLineStart + column.coerceAtMost(nextLineLength)
    }
}

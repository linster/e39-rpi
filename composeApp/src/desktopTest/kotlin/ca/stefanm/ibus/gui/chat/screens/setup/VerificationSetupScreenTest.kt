package ca.stefanm.ibus.gui.chat.screens.setup

import de.connect2x.trixnity.client.verification.VerificationService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VerificationSetupScreenTest {

    @Test
    fun sasEmojiTableHasAll64MatrixSpecEntries() {
        assertEquals(64, SAS_EMOJI_NAMES.size)
        assertEquals("Dog", sasEmojiName(0))
        assertEquals("Cat", sasEmojiName(1))
        assertEquals("Robot", sasEmojiName(31))
        assertEquals("Key", sasEmojiName(47))
        assertEquals("Pin", sasEmojiName(63))
    }

    @Test
    fun sasEmojiNameFallsBackGracefullyForOutOfRangeIndex() {
        assertEquals("✨", sasEmojiName(99, "✨"))
        assertEquals("#99", sasEmojiName(99, null))
    }

    @Test
    fun formatSasDecimalFormatsThreeGroups() {
        assertEquals("4821 - 1930 - 7742", formatSasDecimal(listOf(4821, 1930, 7742)))
    }

    @Test
    fun formatSasEmojiRowsSplitsSevenEmojisIntoTwoCompactRows() {
        val sample = listOf(
            0 to "🐶",
            1 to "🐱",
            2 to "🦁",
            3 to "🐎",
            4 to "🦄",
            5 to "🐷",
            6 to "🐘",
        )
        val rows = formatSasEmojiRows(sample)
        assertEquals(2, rows.size)
        assertEquals("1.Dog  2.Cat  3.Lion  4.Horse", rows[0])
        assertEquals("5.Unicorn  6.Pig  7.Elephant", rows[1])
    }

    @Test
    fun formatPreconditionReasonsProducesReadableText() {
        val text = formatPreconditionReasons(
            setOf(
                VerificationService.SelfVerificationMethods.PreconditionsNotMet.Reason.SyncNotRunning,
                VerificationService.SelfVerificationMethods.PreconditionsNotMet.Reason.DeviceKeysNotFetchedYet,
            )
        )
        assertTrue(text.contains("sync not running"))
        assertTrue(text.contains("fetching device keys"))
    }
}

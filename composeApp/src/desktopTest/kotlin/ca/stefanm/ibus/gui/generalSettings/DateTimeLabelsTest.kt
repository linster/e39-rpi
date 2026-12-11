package ca.stefanm.ibus.gui.generalSettings

import ca.stefanm.ibus.gui.generalSettings.DateTimeLabels.Field
import ca.stefanm.ibus.lib.logging.StdOutLogger
import ca.stefanm.ibus.lib.system.ClockSettings
import ca.stefanm.ibus.lib.system.ClockStatus
import ca.stefanm.ibus.lib.system.FakeClockSettingsRepository
import ca.stefanm.ibus.lib.system.RtcSysfsReader
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDateTime

internal class DateTimeLabelsTest {

    @Test
    fun parsesTimedatectlShow() {
        // As timedatectl show -p NTP -p NTPSynchronized prints it.
        assertEquals(ClockStatus(internetTime = true, synchronized = true), ClockStatus.parse("NTP=yes\nNTPSynchronized=yes\n"))
        assertEquals(ClockStatus(internetTime = false, synchronized = false), ClockStatus.parse("NTP=no\nNTPSynchronized=no\n"))
        assertNull(ClockStatus.parse("Failed to connect to bus"))
    }

    @Test
    fun internetTimeLine() {
        assertEquals("Internet time: synchronized", DateTimeLabels.internetTime(ClockStatus(true, true)))
        assertEquals("Internet time: not synchronized yet", DateTimeLabels.internetTime(ClockStatus(true, false)))
        assertEquals("Internet time: off", DateTimeLabels.internetTime(ClockStatus(false, true)))
        assertEquals("Internet time: unknown", DateTimeLabels.internetTime(null))
    }

    @Test
    fun describesAndRequestsTheTime() {
        val t = LocalDateTime.of(2026, 11, 15, 9, 7, 42)
        assertEquals("Sun 15 Nov 2026, 9:07 AM", DateTimeLabels.describe(t))
        val draft = DateTimeLabels.startingDraft(t)
        assertEquals(0, draft.second)
        // What the image's helper (e39rpi-timezone) accepts.
        assertEquals("set-time 2026-11-15 09:07", ClockSettings.setTimeRequest(draft))
        assertEquals("set-time 2027-01-02 23:04", ClockSettings.setTimeRequest(LocalDateTime.of(2027, 1, 2, 23, 4)))
    }

    @Test
    fun theDayFitsTheMonth() {
        val jan31 = LocalDateTime.of(2026, 1, 31, 10, 0)
        assertEquals(LocalDateTime.of(2026, 2, 28, 10, 0), Field.MONTH.with(jan31, 2))
        assertEquals(LocalDateTime.of(2026, 3, 31, 10, 0), Field.MONTH.with(jan31, 3))
        val leapDay = LocalDateTime.of(2028, 2, 29, 10, 0)
        assertEquals(LocalDateTime.of(2027, 2, 28, 10, 0), Field.YEAR.with(leapDay, 2027))
        assertEquals(1..28, Field.DAY.range(LocalDateTime.of(2026, 2, 10, 0, 0)))
        assertEquals(1..29, Field.DAY.range(leapDay))
        assertEquals(LocalDateTime.of(2026, 1, 31, 23, 59), Field.MINUTE.with(Field.HOUR.with(jan31, 23), 59))
    }

    @Test
    fun rowLabels() {
        val t = LocalDateTime.of(2026, 11, 15, 9, 7)
        assertEquals(
            listOf("Year: 2026", "Month: November", "Day: 15 (Sunday)", "Hour: 09", "Minute: 07"),
            Field.entries.map { it.label(t) }
        )
    }

    @Test
    fun parsesTimedatectlWithRtcAndReadsSysfsRtc() {
        val parsed = ClockStatus.parse("NTP=yes\nNTPSynchronized=yes\nRTCTimeUSec=Thu 2026-12-10 18:00:00 UTC\n")
        assertNotNull(parsed)
        assertTrue(parsed!!.rtcPresent)
        assertNotNull(parsed.rtcTimeUtc)

        val na = ClockStatus.parse("NTP=yes\nNTPSynchronized=yes\nRTCTimeUSec=n/a\n")
        assertNotNull(na)
        assertFalse(na!!.rtcPresent)
        assertNull(na.rtcTimeUtc)

        val root = Files.createTempDirectory("rtc-sysfs-test").toFile()
        try {
            val rtc0 = File(root, "rtc0").apply { mkdirs() }
            File(rtc0, "name").writeText("rtc-rx8130\n")
            File(rtc0, "since_epoch").writeText("1796925600\n")

            val info = RtcSysfsReader(root).read()
            assertNotNull(info)
            assertEquals("rtc-rx8130", info!!.name)
            assertEquals(Instant.ofEpochSecond(1796925600L), info.timeUtc)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun formatsHardwareClockLabelsAcrossStates() {
        val now = Instant.ofEpochSecond(1796925600L)
        assertEquals(
            "Hardware clock: RX8130 (synced)",
            DateTimeLabels.hardwareClock(
                ClockStatus(true, true, rtcPresent = true, rtcName = "rtc-rx8130", rtcTimeUtc = now.minusSeconds(5)),
                nowUtc = now,
            ),
        )
        assertEquals(
            "Hardware clock: PL031 (synced)",
            DateTimeLabels.hardwareClock(
                ClockStatus(true, true, rtcPresent = true, rtcName = "rtc-pl031", rtcTimeUtc = now),
                nowUtc = now,
            ),
        )
        assertEquals(
            "Hardware clock: RX8130 (out of sync)",
            DateTimeLabels.hardwareClock(
                ClockStatus(false, false, rtcPresent = true, rtcName = "rtc-rx8130", rtcTimeUtc = Instant.ofEpochSecond(0)),
                nowUtc = now,
            ),
        )
        assertNull(DateTimeLabels.hardwareClock(ClockStatus(true, true, rtcPresent = false), nowUtc = now))
        assertNull(DateTimeLabels.hardwareClock(null, nowUtc = now))
    }

    @Test
    fun fakeClockRepositoryUpdatesNtpAndManualTime() = runTest {
        val fake = FakeClockSettingsRepository(StdOutLogger())
        assertTrue(fake.canChange())
        assertTrue(fake.status.value!!.rtcPresent)

        assertTrue(fake.setInternetTime(false).isSuccess)
        assertFalse(fake.status.value!!.internetTime)

        val target = LocalDateTime.of(2026, 12, 10, 14, 30)
        assertTrue(fake.setTime(target).isSuccess)
        assertEquals(target, fake.lastManualTime.value)
        assertFalse(fake.status.value!!.internetTime)
        assertNotNull(fake.status.value!!.rtcTimeUtc)

        fake.setCanChange(false)
        assertTrue(fake.setInternetTime(true).isFailure)
    }
}

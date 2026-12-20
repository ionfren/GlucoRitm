package re.abbot.librecr.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.abbot.librecr.app.alarm.AlarmEvaluator
import re.abbot.librecr.app.alarm.AlarmKind
import re.abbot.librecr.app.alarm.WatchMode
import re.abbot.librecr.app.data.AlarmSettings
import re.abbot.librecr.app.stats.GlucoseSample

class AlarmEvaluatorTest {
    private val cfg = AlarmSettings(enabled = true)
    private val daytime = cfg.copy(activeHoursEnabled = true, activeStartMinutes = 480, activeEndMinutes = 1320)
    private val noSnooze: (AlarmKind) -> Boolean = { false }

    @Test
    fun disabledReturnsNull() {
        assertNull(AlarmEvaluator.evaluate(50, cfg.copy(enabled = false), 600, noSnooze))
    }

    @Test
    fun urgentLowIgnoresActiveHours() {
        assertEquals(AlarmKind.URGENT_LOW, AlarmEvaluator.evaluate(50, daytime, 100, noSnooze)?.kind)
        assertNull(AlarmEvaluator.evaluate(50, daytime, 100) { it == AlarmKind.URGENT_LOW })
    }

    @Test
    fun disablingActiveHoursAllowsLowAndHighAllDayWithoutLosingTheWindow() {
        val unrestricted = daytime.copy(activeHoursEnabled = false)
        for (minute in 0 until 24 * 60) {
            assertEquals(AlarmKind.LOW, AlarmEvaluator.evaluate(65, unrestricted, minute, noSnooze)?.kind)
            assertEquals(AlarmKind.HIGH, AlarmEvaluator.evaluate(260, unrestricted, minute, noSnooze)?.kind)
        }
        val scheduled = unrestricted.copy(activeHoursEnabled = true)
        assertNull(AlarmEvaluator.evaluate(65, scheduled, 479, noSnooze))
        assertEquals(AlarmKind.LOW, AlarmEvaluator.evaluate(65, scheduled, 480, noSnooze)?.kind)
        assertNull(AlarmEvaluator.evaluate(260, scheduled, 1320, noSnooze))
    }

    @Test
    fun disablingActiveHoursDoesNotEnableDisabledAlarms() {
        val c = daytime.copy(activeHoursEnabled = false, lowEnabled = false)
        assertNull(AlarmEvaluator.evaluate(65, c, 100, noSnooze))
        assertNull(AlarmEvaluator.evaluate(260, c.copy(enabled = false), 100, noSnooze))
    }

    @Test
    fun highDetected() {
        assertEquals(AlarmKind.HIGH, AlarmEvaluator.evaluate(260, cfg, 600, noSnooze)?.kind)
    }

    @Test
    fun snoozeSuppressesThatKind() {
        assertNull(AlarmEvaluator.evaluate(65, cfg, 600) { it == AlarmKind.LOW })
    }

    @Test
    fun activeWindowWrapsMidnight() {
        assertTrue(AlarmEvaluator.inWindow(1320, 1320, 480))
        assertTrue(AlarmEvaluator.inWindow(0, 1320, 480))
        assertTrue(AlarmEvaluator.inWindow(30, 1320, 480))
        assertFalse(AlarmEvaluator.inWindow(480, 1320, 480))
        assertFalse(AlarmEvaluator.inWindow(600, 1320, 480))
    }

    @Test
    fun equalEndpointsAllowAlarmsAllDay() {
        val c = daytime.copy(activeEndMinutes = 480)
        assertEquals(AlarmKind.LOW, AlarmEvaluator.evaluate(65, c, 0, noSnooze)?.kind)
        assertEquals(AlarmKind.HIGH, AlarmEvaluator.evaluate(260, c, 480, noSnooze)?.kind)
    }

    @Test
    fun rawBreachIgnoresEnableAndSnooze() {
        assertEquals(AlarmKind.HIGH, AlarmEvaluator.rawBreach(260, cfg.copy(enabled = false)))
        assertNull(AlarmEvaluator.rawBreach(120, cfg))
    }

    private val watch = cfg.copy(
        watchGentleWakeEnabled = true, watchGentleHoursEnabled = true,
        watchGentleStartMinutes = 22 * 60, watchGentleEndMinutes = 7 * 60,
    )

    @Test
    fun disablingWatchHoursKeepsGentleWakeAvailableAllDay() {
        val allDay = watch.copy(watchGentleHoursEnabled = false)
        for (minute in 0 until 24 * 60) {
            assertEquals(WatchMode.GENTLE_FIRST, AlarmEvaluator.watchMode(allDay, AlarmKind.LOW, minute))
            assertEquals(WatchMode.ALONGSIDE, AlarmEvaluator.watchMode(allDay, AlarmKind.URGENT_LOW, minute))
        }
        val disabled = allDay.copy(watchGentleWakeEnabled = false)
        assertEquals(WatchMode.OFF, AlarmEvaluator.watchMode(disabled, AlarmKind.LOW, 0))
        assertEquals(WatchMode.OFF, AlarmEvaluator.watchMode(disabled, AlarmKind.URGENT_LOW, 0))
    }

    @Test
    fun watchHoursWrapMidnightAndOnlyIncludeTheStartBoundary() {
        assertEquals(WatchMode.GENTLE_FIRST, AlarmEvaluator.watchMode(watch, AlarmKind.HIGH, 22 * 60))
        assertEquals(WatchMode.ALONGSIDE, AlarmEvaluator.watchMode(watch, AlarmKind.URGENT_LOW, 0))
        assertEquals(WatchMode.OFF, AlarmEvaluator.watchMode(watch, AlarmKind.HIGH, 7 * 60))
        assertEquals(WatchMode.OFF, AlarmEvaluator.watchMode(watch, AlarmKind.URGENT_LOW, 12 * 60))
        val equal = watch.copy(watchGentleEndMinutes = watch.watchGentleStartMinutes)
        assertEquals(WatchMode.GENTLE_FIRST, AlarmEvaluator.watchMode(equal, AlarmKind.PERSISTENT_HIGH, 12 * 60))
    }

    @Test
    fun watchHoursOnlyRouteAlarmsAllowedByTheGeneralSchedule() {
        val c = watch.copy(activeHoursEnabled = true, activeStartMinutes = 8 * 60, activeEndMinutes = 20 * 60)
        assertNull(AlarmEvaluator.evaluate(65, c.copy(watchGentleHoursEnabled = false), 0, noSnooze))
        val low = requireNotNull(AlarmEvaluator.evaluate(65, c, 12 * 60, noSnooze))
        assertEquals(WatchMode.OFF, AlarmEvaluator.watchMode(c, low.kind, 12 * 60))
        val urgent = requireNotNull(AlarmEvaluator.evaluate(50, c, 0, noSnooze))
        assertEquals(WatchMode.ALONGSIDE, AlarmEvaluator.watchMode(c, urgent.kind, 0))
    }

    // ---- persistent (sustained) alarms ----

    private val now = 1_700_000_000_000L

    /** One sample per minute spanning the last [minutes], oldest first. */
    private fun series(minutes: Int, mgdl: (Int) -> Int): List<GlucoseSample> =
        (0..minutes).map { i -> GlucoseSample(mgdl(i), now - (minutes - i) * 60_000L) }

    @Test
    fun persistentHighFiresWhenSustainedAcrossWindow() {
        val c = AlarmSettings(enabled = true, persistentHighEnabled = true, persistentHighMgDl = 180, persistentHighMinutes = 60)
        val d = AlarmEvaluator.persistentDecision(series(65) { 200 }, now, 600, c, noSnooze)
        assertEquals(AlarmKind.PERSISTENT_HIGH, d?.kind)
    }

    @Test
    fun persistentHighSkippedIfOneReadingDropsInRange() {
        val c = AlarmSettings(enabled = true, persistentHighEnabled = true, persistentHighMgDl = 180, persistentHighMinutes = 60)
        val samples = series(65) { i -> if (i == 30) 120 else 200 }
        assertNull(AlarmEvaluator.persistentDecision(samples, now, 600, c, noSnooze))
    }

    @Test
    fun persistentLowFiresWhenSustained() {
        val c = AlarmSettings(enabled = true, persistentLowEnabled = true, persistentLowMgDl = 70, persistentLowMinutes = 30)
        val d = AlarmEvaluator.persistentDecision(series(35) { 60 }, now, 600, c, noSnooze)
        assertEquals(AlarmKind.PERSISTENT_LOW, d?.kind)
    }

    @Test
    fun persistentLowRespectsTheActiveHoursSwitch() {
        val c = daytime.copy(persistentLowEnabled = true, persistentLowMinutes = 30)
        val samples = series(35) { 60 }
        assertNull(AlarmEvaluator.persistentDecision(samples, now, 479, c, noSnooze))
        val unrestricted = c.copy(activeHoursEnabled = false)
        assertEquals(AlarmKind.PERSISTENT_LOW, AlarmEvaluator.persistentDecision(samples, now, 479, unrestricted, noSnooze)?.kind)
    }

    @Test
    fun persistentNotFiredWhenWindowUncovered() {
        val c = AlarmSettings(enabled = true, persistentHighEnabled = true, persistentHighMgDl = 180, persistentHighMinutes = 60)
        val sparse = listOf(GlucoseSample(200, now - 60_000L), GlucoseSample(200, now)) // only 2 recent points
        assertNull(AlarmEvaluator.persistentDecision(sparse, now, 600, c, noSnooze))
    }

    @Test
    fun persistentRespectsSnooze() {
        val c = AlarmSettings(enabled = true, persistentHighEnabled = true, persistentHighMgDl = 180, persistentHighMinutes = 60)
        assertNull(AlarmEvaluator.persistentDecision(series(65) { 200 }, now, 600, c) { it == AlarmKind.PERSISTENT_HIGH })
    }

    @Test
    fun persistentRawKindIgnoresMasterAndSnooze() {
        val c = AlarmSettings(persistentHighEnabled = true, persistentHighMgDl = 180, persistentHighMinutes = 60)
        assertEquals(AlarmKind.PERSISTENT_HIGH, AlarmEvaluator.persistentRawKind(series(65) { 200 }, now, c))
    }
}

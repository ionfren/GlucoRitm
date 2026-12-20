package re.abbot.librecr.app.alarm

import android.app.AlarmManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Calendar
import re.abbot.librecr.app.data.AlarmSettings
import re.abbot.librecr.app.data.SettingsStore

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlarmHoursTest {
    private val app = RuntimeEnvironment.getApplication()
    private val job = Job()
    private val preferences by lazy {
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            app.preferencesDataStoreFile("alarm_hours_test")
        }
    }
    private val overnight = AlarmSettings(
        enabled = true, activeHoursEnabled = true, activeStartMinutes = 22 * 60, activeEndMinutes = 7 * 60,
    )

    @After
    fun closeStore() = runBlocking { job.cancelAndJoin() }

    @Test
    fun switchingOffAndBackOnKeepsTheSavedHoursAndMasterSwitch() = runBlocking {
        val store = SettingsStore(preferences)
        assertFalse(store.current().alarms.activeHoursEnabled)
        assertFalse(store.current().alarms.watchGentleHoursEnabled)
        store.setAlarms(overnight)
        store.setAlarms(store.current().alarms.copy(activeHoursEnabled = false))

        val saved = SettingsStore(preferences).current().alarms
        assertEquals(overnight.copy(activeHoursEnabled = false), saved)
        assertTrue(AlarmEvaluator.withinActiveHours(saved, 12 * 60))
        store.setAlarms(saved.copy(activeHoursEnabled = true))
        assertEquals(overnight, store.current().alarms)
        assertFalse(AlarmEvaluator.withinActiveHours(store.current().alarms, 12 * 60))
    }

    @Test
    fun existingWatchWindowIsPreservedUntilExplicitlySwitchedOff() = runBlocking {
        // Simulate an upgrade from the version with no separate watch hours switch.
        preferences.edit {
            it[booleanPreferencesKey("alarm_enabled")] = true
            it[booleanPreferencesKey("alarm_watch_gentle_enabled")] = true
            it[intPreferencesKey("alarm_watch_gentle_start")] = 23 * 60
            it[intPreferencesKey("alarm_watch_gentle_end")] = 6 * 60
        }

        val store = SettingsStore(preferences)
        val original = store.current().alarms
        assertTrue(original.watchGentleWakeEnabled)
        assertTrue(original.watchGentleHoursEnabled)
        assertEquals(WatchMode.OFF, AlarmEvaluator.watchMode(original, AlarmKind.LOW, 12 * 60))
        store.setAlarms(original.copy(watchGentleHoursEnabled = false))
        val unrestricted = SettingsStore(preferences).current().alarms
        assertFalse(unrestricted.watchGentleHoursEnabled)
        assertEquals(WatchMode.GENTLE_FIRST, AlarmEvaluator.watchMode(unrestricted, AlarmKind.LOW, 12 * 60))
        store.setAlarms(unrestricted.copy(watchGentleHoursEnabled = true))
        val restored = store.current().alarms
        assertEquals(23 * 60, restored.watchGentleStartMinutes)
        assertEquals(6 * 60, restored.watchGentleEndMinutes)
        assertEquals(original, restored)
    }

    @Test
    fun turningOffHoursReplacesADeferredMissingReadingsCheckButRespectsFreshReadings() {
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        // Keep both windows ahead of the actual wall clock, including when the test runs at night.
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        fun hoursAhead(offset: Int) = ((hour + offset) % 24) * 60
        val later = overnight.copy(activeStartMinutes = hoursAhead(5), activeEndMinutes = hoursAhead(7))
        val earlier = later.copy(activeStartMinutes = hoursAhead(4))
        val unrestricted = earlier.copy(activeHoursEnabled = false)

        StalenessWatchdog.onSettingsChanged(app, later, earlier)
        val before = System.currentTimeMillis()
        assertTrue(alarms.scheduledAlarms.single().triggerAtMs > before)
        StalenessWatchdog.onSettingsChanged(app, earlier, unrestricted)
        assertTrue(alarms.scheduledAlarms.single().triggerAtMs in before..System.currentTimeMillis())

        StalenessWatchdog.onFreshReading(app)
        val due = alarms.scheduledAlarms.single().triggerAtMs
        assertTrue(due > System.currentTimeMillis())
        StalenessWatchdog.onSettingsChanged(app, unrestricted, earlier)
        StalenessWatchdog.onSettingsChanged(app, earlier, unrestricted)
        assertEquals(due, alarms.scheduledAlarms.single().triggerAtMs)
    }
}

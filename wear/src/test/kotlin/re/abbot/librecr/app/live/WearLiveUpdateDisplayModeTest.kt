package re.abbot.librecr.app.live

import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import re.abbot.librecr.app.data.GlucoseUnit
import re.abbot.librecr.app.data.SensorStateStore

class WearLiveUpdateDisplayModeTest {
    private val receivedAt = 1_000_000L
    private val content = WearLiveUpdateContent.from(
        null, SensorStateStore.LastGlucose(100, 120, "RISING", receivedAt, 2.0),
        GlucoseUnit.MG_DL, null, nowMs = receivedAt,
    )

    @Test
    fun `existing installations and unknown preferences keep the full display`() {
        assertEquals(WearLiveUpdateDisplayMode.FULL, WearLiveUpdateDisplayMode.fromPreference(null))
        assertEquals(WearLiveUpdateDisplayMode.FULL, WearLiveUpdateDisplayMode.fromPreference("unknown"))
        WearLiveUpdateDisplayMode.entries.forEach {
            assertEquals(it, WearLiveUpdateDisplayMode.fromPreference(it.preferenceValue))
        }
    }

    @Test
    fun `icon mode remains opted in while hiding still respects service ownership`() {
        val fields = WearLiveUpdateDisplayMode.APP_ICON.fields(WearLiveUpdateField.ALL)
        assertEquals(emptySet<WearLiveUpdateField>(), fields)
        assertEquals(WearLiveUpdateMode.LIVE_WITHOUT_AGE, WearLiveUpdateMode.from(true, false, fields))
        assertEquals(WearLiveUpdateMode.LIVE_WITHOUT_AGE, WearLiveUpdateMode.from(true, true, fields))
        assertEquals(WearLiveUpdateMode.SERVICE, WearLiveUpdateMode.from(false, true, fields))
        assertEquals(WearLiveUpdateMode.HIDDEN, WearLiveUpdateMode.from(false, false, fields))
    }

    @Test
    fun `switching modes updates the same reading but icon mode ignores elapsed minutes and time zone`() {
        val full = content.notificationKey(true, false, receivedAt)
        val icon = content.notificationKey(true, false, receivedAt, fields = emptySet())
        assertNotEquals(full, icon)
        assertNull(icon.ageMinutes)
        assertNull(icon.observationTime)
        assertEquals(icon, content.notificationKey(true, false, receivedAt + 130_000L,
            zoneId = ZoneId.of("Europe/Brussels"), fields = emptySet()))
        assertEquals(icon, content.notificationKey(true, false, receivedAt + 130_000L,
            zoneId = ZoneOffset.UTC, fields = emptySet()))
    }

    @Test
    fun `changing saved presentation while hidden does not change the ordinary service notification`() {
        assertEquals(content.notificationKey(false, true, receivedAt),
            content.notificationKey(false, true, receivedAt, fields = emptySet()))
    }

    @Test
    fun `only custom mode reads the saved nonempty selection`() {
        val all = WearLiveUpdateField.ALL
        val selection = setOf(WearLiveUpdateField.DELTA, WearLiveUpdateField.AGE)
        assertEquals(all, WearLiveUpdateField.fromPreference(null))
        assertEquals(all, WearLiveUpdateField.fromPreference(emptySet()))
        assertEquals(all, WearLiveUpdateField.fromPreference(setOf("unknown")))
        assertEquals(selection, WearLiveUpdateField.fromPreference(setOf("delta", "age", "unknown")))
        assertEquals(all, WearLiveUpdateDisplayMode.FULL.fields(selection))
        assertEquals(emptySet<WearLiveUpdateField>(), WearLiveUpdateDisplayMode.APP_ICON.fields(selection))
        assertEquals(selection, WearLiveUpdateDisplayMode.CUSTOM.fields(selection))
        assertEquals(all, WearLiveUpdateDisplayMode.CUSTOM.fields(emptySet()))
    }

    @Test
    fun `all custom combinations format only their selected text and schedule age only when shown`() {
        val expected = listOf(
            "", "", "120", "120", "+2", "+2", "120  ·  +2", "120  ·  +2",
            "2 m.", "2 m.", "120 · 2 m.", "120 · 2 m.", "+2 · 2 m.", "+2 · 2 m.",
            "120  ·  +2 · 2 m.", "120  ·  +2 · 2 m.",
        )
        val keys = mutableSetOf<WearLiveUpdateNotificationKey>()
        expected.forEachIndexed { bits, text ->
            val fields = WearLiveUpdateField.entries.filter { bits and (1 shl it.ordinal) != 0 }.toSet()
            val now = receivedAt + 125_000L
            assertEquals(fields.toString(), text, content.chipText(now, fields))
            val key = content.notificationKey(true, true, now, fields = fields)
            keys += key
            val next = content.notificationKey(true, true, now + 60_000L, fields = fields)
            val showsAge = WearLiveUpdateField.AGE in fields
            assertEquals(showsAge, WearLiveUpdateMode.from(true, true, fields) == WearLiveUpdateMode.LIVE)
            assertEquals(showsAge, key != next)
            assertEquals(showsAge, key.observationTime != null)
            assertEquals(showsAge, key.ageMinutes != null)
            assertEquals(content.notificationKey(false, true, now),
                content.notificationKey(false, true, now, fields = fields))
        }
        assertEquals(16, keys.size)
    }
}

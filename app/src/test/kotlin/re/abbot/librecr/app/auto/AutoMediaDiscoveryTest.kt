package re.abbot.librecr.app.auto

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import re.abbot.librecr.app.data.AppSettings
import re.abbot.librecr.app.data.AutoMediaTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoMediaDiscoveryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun `media discovery is opt in and independent of the notification switch`() {
        val pm = context.packageManager
        val component = ComponentName(context, GlucoseMediaBrowserService::class.java)
        assertFalse(AppSettings(androidAutoNotificationsEnabled = true).androidAutoMediaEnabled)
        assertEquals(AutoMediaTheme.SYSTEM, AppSettings().androidAutoMediaTheme)
        assertFalse(pm.getServiceInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS).enabled)
        setAutoBrowserEnabled(context, true)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, pm.getComponentEnabledSetting(component))
        setAutoBrowserEnabled(context, false)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, pm.getComponentEnabledSetting(component))
    }

    @Test fun `only the Android Auto package under its own uid can browse`() {
        val pm = context.packageManager
        val auto = "com.google.android.projection.gearhead"
        shadowOf(pm).setPackagesForUid(12345, auto)
        shadowOf(pm).setPackagesForUid(12346, "other.client")
        assertTrue(isAutoBrowserClient(pm, auto, 12345))
        assertFalse(isAutoBrowserClient(pm, auto, 12346))
        assertFalse(isAutoBrowserClient(pm, "other.client", 12346))
        assertFalse(isAutoBrowserClient(pm, auto, 12347))
    }
}

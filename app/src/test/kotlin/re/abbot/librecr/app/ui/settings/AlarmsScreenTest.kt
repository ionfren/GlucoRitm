package re.abbot.librecr.app.ui.settings

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.core.view.allViews
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import re.abbot.librecr.app.R
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port")
class AlarmsScreenTest {
    @Test
    fun watchScheduleSwitchIsVisibleEvenWhenGentleWakeIsOff() {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.setContent { AlarmsScreen() }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            val root = activity.window.decorView.allViews.filterIsInstance<ViewRootForTest>().single()
            val nodes = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            for (resource in listOf(R.string.alarms_watch_enable, R.string.alarms_watch_hours_enable)) {
                val label = activity.getString(resource)
                val rowLabel = nodes.single { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                }
                assertTrue(label, !rowLabel.boundsInRoot.isEmpty)
                assertTrue(label, nodes.any {
                    it.config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.Off &&
                        rowLabel.boundsInRoot.center.y in it.boundsInRoot.top..it.boundsInRoot.bottom
                })
            }
        }
    }
}

package re.abbot.librecr.app.auto

import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.abbot.librecr.app.R
import re.abbot.librecr.app.data.AutoMediaTheme
import re.abbot.librecr.app.widget.GlucoseWidgetModel
import re.abbot.librecr.app.widget.glucoseWidgetUi
import re.abbot.librecr.app.widget.previewGlucoseWidgetUi

/** Exercise real framework callbacks and bitmap transport without connecting a car or a sensor. */
class AutoMediaSessionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun playPauseStopAndDisconnectNeverFreezeOrRestoreAnOldValue() {
        val now = System.currentTimeMillis()
        val sample = previewGlucoseWidgetUi(now)
        val day = autoMediaMetadata(autoMediaContext(context, AutoMediaTheme.LIGHT), sample, now)
        val night = autoMediaMetadata(autoMediaContext(context, AutoMediaTheme.DARK), sample, now)
        val empty = autoMediaMetadata(context, glucoseWidgetUi(GlucoseWidgetModel(), now), now)
        lateinit var player: AutoMediaSession
        instrumentation.runOnMainSync { player = AutoMediaSession(context) }
        try {
            val controller = MediaController(context, player.token)
            val controls = controller.transportControls
            fun awaitState(expected: Int) {
                val deadline = SystemClock.elapsedRealtime() + 3_000
                while (controller.playbackState?.state != expected && SystemClock.elapsedRealtime() < deadline) {
                    SystemClock.sleep(20)
                }
                assertEquals(expected, controller.playbackState?.state)
            }
            awaitState(PlaybackState.STATE_STOPPED)
            assertNull(controller.metadata)
            instrumentation.runOnMainSync { player.update(day) }
            awaitState(PlaybackState.STATE_PAUSED)
            assertTrue(player.reading!!.isPlayable)
            assertEquals(GLUCOSE_MEDIA_ID, player.reading!!.mediaId)
            val light = controller.metadata!!.description.iconBitmap!!
            controls.playFromMediaId(GLUCOSE_MEDIA_ID, null)
            awaitState(PlaybackState.STATE_PLAYING)
            instrumentation.runOnMainSync { player.update(night) }
            assertTrue(controller.metadata!!.description.title.toString().startsWith("112 mg/dL"))
            assertTrue(light.getPixel(0, 0) != controller.metadata!!.description.iconBitmap!!.getPixel(0, 0))
            controls.pause()
            awaitState(PlaybackState.STATE_PAUSED)
            instrumentation.runOnMainSync { player.update(empty) }
            assertEquals(context.getString(R.string.widget_no_reading), controller.metadata!!.description.title)
            controls.stop()
            awaitState(PlaybackState.STATE_STOPPED)
            assertNull(controller.metadata)
            instrumentation.runOnMainSync { player.update(day) }
            assertNull(controller.metadata)
            controls.play()
            awaitState(PlaybackState.STATE_PLAYING)
            assertNotNull(controller.metadata)
            instrumentation.runOnMainSync { player.clear() }
            awaitState(PlaybackState.STATE_STOPPED)
            assertNull(controller.metadata)
            assertNull(player.reading)

            // A new connection can request the only item while the first cover is still loading.
            controls.playFromSearch("", null)
            instrumentation.waitForIdleSync()
            assertNull(controller.metadata)
            instrumentation.runOnMainSync { player.update(empty) }
            awaitState(PlaybackState.STATE_PLAYING)
            assertEquals(context.getString(R.string.widget_no_reading), controller.metadata!!.description.title)
        } finally {
            instrumentation.runOnMainSync { player.release() }
        }
    }
}

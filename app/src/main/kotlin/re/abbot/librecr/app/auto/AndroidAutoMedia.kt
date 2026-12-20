package re.abbot.librecr.app.auto

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.media.MediaMetadata
import android.media.browse.MediaBrowser.MediaItem
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.abbot.librecr.app.GlucoRitm
import re.abbot.librecr.app.log.BleLog
import re.abbot.librecr.app.widget.GlucoseWidgetUpdater
import re.abbot.librecr.app.widget.WidgetReadingStatus
import re.abbot.librecr.app.widget.glucoseWidgetUi

/**
 * Projection owns the session, so switching to music can unbind the browser without losing
 * the glucose card. A browser bound before projection gets the same token, with no data.
 * Session access and browser callbacks are confined to the main thread.
 */
internal object AndroidAutoMedia {
    private var player: AutoMediaSession? = null
    private var onChanged: (() -> Unit)? = null
    private var projecting = false
    val reading: MediaItem? get() = player?.reading

    fun attach(context: Context, notify: () -> Unit): MediaSession.Token {
        onChanged = notify
        return session(context).token
    }

    fun detach() {
        onChanged = null
        releaseIfIdle()
    }

    private fun session(context: Context) = player ?: AutoMediaSession(context).also { player = it }

    private fun releaseIfIdle() {
        if (!projecting && onChanged == null) {
            player?.release()
            player = null
        }
    }

    fun start(context: Context) {
        val enabled = GlucoRitm.settings.settingsFlow.map { it.androidAutoMediaEnabled }.distinctUntilChanged()
        GlucoRitm.appScope.launch {
            enabled.collect { value ->
                try {
                    setAutoBrowserEnabled(context, value)
                } catch (error: RuntimeException) {
                    BleLog.log("android-auto: media discovery failed: ${error.javaClass.simpleName}")
                }
            }
        }
        GlucoRitm.appScope.launch(Dispatchers.Main.immediate) {
            combine(enabled, AndroidAutoGlucoseNotifications.isProjected) { optedIn, projected -> optedIn && projected }
                .distinctUntilChanged()
                .collectLatest { active ->
                    if (!active) return@collectLatest
                    while (true) {
                        projecting = true
                        try {
                            observeDrive(context)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            BleLog.log("android-auto: media session failed: ${error.javaClass.simpleName}")
                        } finally {
                            projecting = false
                            player?.clear()
                            onChanged?.invoke()
                            releaseIfIdle()
                        }
                        delay(10_000L)
                    }
                }
        }
    }

    private suspend fun observeDrive(context: Context) = coroutineScope {
        val session = session(context)
        val configuration = MutableStateFlow(0)
        val callbacks = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) { configuration.value++ }
            override fun onLowMemory() = Unit
        }
        context.registerComponentCallbacks(callbacks)
        try {
            // The home widget ticker is inactive if no widgets are placed. Keep SQLite reads
            // separate so a slow chart refresh cannot delay expiry of the current number.
            launch(Dispatchers.Default) {
                while (true) {
                    GlucoseWidgetUpdater.ensureChartHistory()
                    delay(MINUTE_MS)
                }
            }
            val themes = GlucoRitm.settings.settingsFlow.map { it.androidAutoMediaTheme }.distinctUntilChanged()
            combine(GlucoseWidgetUpdater.models(), themes, configuration) { model, theme, _ -> model to theme }
                .collectLatest { (model, theme) ->
                    val themed = autoMediaContext(context, theme)
                    while (true) {
                        val now = System.currentTimeMillis()
                        val (ui, metadata) = withContext(Dispatchers.Default) {
                            val ui = glucoseWidgetUi(model, now)
                            ui to autoMediaMetadata(themed, ui, now)
                        }
                        // Align ticks with the measurement, including the six-minute stale boundary.
                        val reference = if (ui.status == WidgetReadingStatus.WARMUP) {
                            model.input.warmupStartedAtMs
                        } else ui.measuredAtMs
                        val next = now + MINUTE_MS - Math.floorMod(now - (reference ?: now), MINUTE_MS)
                        // A slow render can straddle the expiry boundary or a disconnect.
                        if (!AndroidAutoGlucoseNotifications.isProjected.value) return@collectLatest
                        if (System.currentTimeMillis() >= next) continue
                        session.update(metadata)
                        onChanged?.invoke()
                        delay((next - System.currentTimeMillis()).coerceAtLeast(1L))
                    }
                }
        } finally {
            context.unregisterComponentCallbacks(callbacks)
        }
    }
}

/** Silent transport. Never request audio focus, open an audio stream or auto-play on connection. */
internal class AutoMediaSession(context: Context) {
    private val session = MediaSession(context, "GlucoRitm-Auto")
    val token: MediaSession.Token get() = session.sessionToken
    private var content: MediaMetadata? = null
    val reading: MediaItem? get() = content?.let { MediaItem(it.description, MediaItem.FLAG_PLAYABLE) }
    private var state = PlaybackState.STATE_PAUSED

    init {
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = changeState(PlaybackState.STATE_PLAYING)
            override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                if (mediaId == GLUCOSE_MEDIA_ID) onPlay()
            }
            // This source has only one item. Do not retain or log the voice query.
            override fun onPlayFromSearch(query: String?, extras: Bundle?) = onPlay()
            override fun onPause() = changeState(PlaybackState.STATE_PAUSED)
            override fun onStop() = changeState(PlaybackState.STATE_STOPPED)
        })
        session.setPlaybackState(playbackState(PlaybackState.STATE_STOPPED))
    }

    fun update(metadata: MediaMetadata) {
        val first = content == null
        content = metadata
        // A paused session remains swipeable while music is playing. Never freeze an old value.
        if (state != PlaybackState.STATE_STOPPED) session.setMetadata(metadata)
        if (first) changeState(state)
    }

    private fun changeState(next: Int) {
        // A controller can request Play before DataStore and artwork are ready.
        val previous = state
        state = next
        if (content == null) return
        if (next == PlaybackState.STATE_STOPPED) session.setMetadata(null)
        else if (previous == PlaybackState.STATE_STOPPED) session.setMetadata(content)
        session.setPlaybackState(playbackState(state))
        session.isActive = state != PlaybackState.STATE_STOPPED
    }

    private fun playbackState(state: Int): PlaybackState {
        val playing = state == PlaybackState.STATE_PLAYING
        val toggle = if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
        return PlaybackState.Builder()
            .setActions(toggle or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or
                PlaybackState.ACTION_PLAY_FROM_SEARCH or PlaybackState.ACTION_STOP)
            .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (playing) 1f else 0f)
            .build()
    }

    fun clear() {
        content = null
        state = PlaybackState.STATE_PAUSED
        session.isActive = false
        session.setMetadata(null)
        session.setPlaybackState(playbackState(PlaybackState.STATE_STOPPED))
    }

    fun release() = session.release()
}

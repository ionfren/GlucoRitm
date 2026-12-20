package re.abbot.librecr.app.auto

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaDescription
import android.media.browse.MediaBrowser.MediaItem
import android.os.Bundle
import android.service.media.MediaBrowserService
import androidx.core.net.toUri
import re.abbot.librecr.app.GlucoRitm
import re.abbot.librecr.app.R

private const val AUTO_PACKAGE = "com.google.android.projection.gearhead"
private const val ROOT_ID = "root"
private const val TAB_ID = "live"

/** The disabled manifest default also keeps GlucoRitm out of other media pickers until opt-in. */
internal fun setAutoBrowserEnabled(context: Context, enabled: Boolean) {
    val component = ComponentName(context, GlucoseMediaBrowserService::class.java)
    val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
    val pm = context.packageManager
    if (pm.getComponentEnabledSetting(component) != state) {
        pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
    }
}

internal fun isAutoBrowserClient(pm: PackageManager, name: String, uid: Int): Boolean =
    name == AUTO_PACKAGE && pm.getPackagesForUid(uid)?.contains(name) == true

/** One browsable tab and one playable reading. Never put a measurement in an ID or a URI. */
class GlucoseMediaBrowserService : MediaBrowserService() {
    override fun onCreate() {
        super.onCreate()
        GlucoRitm.init(applicationContext)
        sessionToken = AndroidAutoMedia.attach(applicationContext) { notifyChildrenChanged(TAB_ID) }
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? =
        if (isAutoBrowserClient(packageManager, clientPackageName, clientUid)) BrowserRoot(ROOT_ID, null) else null

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaItem>>) {
        val item = when (parentId) {
            ROOT_ID -> tab()
            TAB_ID -> AndroidAutoMedia.reading
            else -> null
        }
        result.sendResult(listOfNotNull(item).toMutableList())
    }

    override fun onLoadItem(itemId: String, result: Result<MediaItem>) {
        result.sendResult(when (itemId) {
            TAB_ID -> tab()
            GLUCOSE_MEDIA_ID -> AndroidAutoMedia.reading
            else -> null
        })
    }

    private fun tab() = MediaItem(
        MediaDescription.Builder()
            .setMediaId(TAB_ID)
            .setTitle(getString(R.string.live_updates_notification_title))
            .setIconUri("android.resource://$packageName/drawable/ic_notification_glucose".toUri())
            .build(),
        MediaItem.FLAG_BROWSABLE,
    )

    override fun onDestroy() {
        AndroidAutoMedia.detach()
        super.onDestroy()
    }
}

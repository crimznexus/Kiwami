package ani.dantotsu.offline

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import ani.dantotsu.R
import ani.dantotsu.download.DownloadsManager
import ani.dantotsu.download.findValidName
import ani.dantotsu.home.NoInternet
import ani.dantotsu.isOnline
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.snackString
import ani.dantotsu.startMainActivity
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * The single place that decides whether Kiwami is offline and moves between the online app
 * and the offline (downloads) screen.
 *
 * Kiwami is offline when there is no usable connection, or when the user switched Offline mode
 * on (to save data, or to stay in their downloads). Every Offline mode switch goes through
 * [setForced], so turning it on always opens the downloads and turning it off always returns to
 * the online app, whichever settings screen it came from.
 */
object OfflineMode {

    /** Whether the user switched Offline mode on. */
    val isForced: Boolean get() = PrefManager.getVal(PrefName.OfflineMode)

    /** Whether Kiwami should work from downloads only right now. */
    fun isOffline(context: Context): Boolean = isForced || !isOnline(context)

    /** Switches Offline mode on or off and goes to the matching screen. */
    fun setForced(activity: Activity, forced: Boolean) {
        if (forced) enter(activity) else exit(activity)
    }

    /** Opens the offline screen; with [forced], also keeps the app offline until switched off. */
    fun enter(activity: Activity, forced: Boolean = true) {
        if (forced) PrefManager.setVal(PrefName.OfflineMode, true)
        activity.startActivity(
            Intent(activity, NoInternet::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        activity.finish()
    }

    /**
     * Leaves offline mode and returns to the online app. Returns false, telling the user why,
     * when there is still no connection.
     */
    fun exit(activity: Activity): Boolean {
        PrefManager.setVal(PrefName.OfflineMode, false)
        if (!isOnline(activity)) {
            snackString(activity.getString(R.string.offline_still_no_connection), activity)
            return false
        }
        startMainActivity(activity)
        return true
    }

    /** Distinct downloaded titles: anime, then manga and novels together. */
    fun downloadCounts(): Pair<Int, Int> {
        val downloads = Injekt.get<DownloadsManager>()
        val anime = downloads.animeDownloadedTypes.distinctBy { it.titleName.findValidName() }.size
        val reading = (downloads.mangaDownloadedTypes + downloads.novelDownloadedTypes)
            .distinctBy { it.type to it.titleName.findValidName() }.size
        return anime to reading
    }

    /**
     * Calls [onChange] on the main thread whenever the device gains or loses a usable
     * connection, for as long as [owner] is alive.
     */
    fun observeConnection(context: Context, owner: LifecycleOwner, onChange: (online: Boolean) -> Unit) {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val main = Handler(Looper.getMainLooper())
        var last: Boolean? = null
        fun report() {
            main.post {
                val online = isOnline(context)
                if (online != last) {
                    last = online
                    onChange(online)
                }
            }
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = report()
            override fun onLost(network: Network) = report()
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = report()
        }
        owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                last = isOnline(context)
                try {
                    manager.registerDefaultNetworkCallback(callback)
                } catch (_: Exception) {
                    // Too many callbacks registered, or no permission: connectivity just isn't watched.
                }
            }

            override fun onDestroy(owner: LifecycleOwner) {
                try {
                    manager.unregisterNetworkCallback(callback)
                } catch (_: Exception) {
                }
            }
        })
    }
}

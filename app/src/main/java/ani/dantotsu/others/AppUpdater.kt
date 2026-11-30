package ani.dantotsu.others

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.getSystemService
import androidx.fragment.app.FragmentActivity
import ani.dantotsu.App
import ani.dantotsu.BuildConfig
import ani.dantotsu.R
import ani.dantotsu.buildMarkwon
import ani.dantotsu.Mapper
import ani.dantotsu.defaultHeaders
import ani.dantotsu.logError
import ani.dantotsu.okHttpClient
import ani.dantotsu.openLinkInBrowser
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.snackString
import ani.dantotsu.toast
import ani.dantotsu.tryWithSuspend
import ani.dantotsu.util.Logger
import eu.kanade.tachiyomi.data.notification.Notifications.CHANNEL_APP_UPDATE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.CacheControl
import okhttp3.Request
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/** Checks Kiwami's GitHub releases and, on request, downloads and installs the newer APK. */
object AppUpdater {

    suspend fun check(activity: FragmentActivity, post: Boolean = false) {
        if (post) snackString(activity.getString(R.string.checking_for_update))
        val repo = activity.getString(R.string.repo)
        tryWithSuspend {
            val release = try {
                latestRelease(repo)
            } catch (e: Exception) {
                Logger.log("Update check failed: ${e.message}")
                if (post) snackString(activity.getString(R.string.update_check_failed))
                return@tryWithSuspend
            }
            val version = release.tagName.removePrefix("v")
            val dontShow = PrefManager.getCustomVal("dont_ask_for_update_$version", false)
            if (!isNewer(version, BuildConfig.VERSION_NAME) || (dontShow && !post) || activity.isDestroyed) {
                if (post) snackString(activity.getString(R.string.no_update_found))
                return@tryWithSuspend
            }
            activity.runOnUiThread {
                CustomBottomDialog.newInstance().apply {
                    setTitleText("Update ${activity.getString(R.string.available)}: $version")
                    addView(TextView(activity).apply {
                        val markdown = try {
                            buildMarkwon(activity, false)
                        } catch (e: IllegalArgumentException) {
                            return@runOnUiThread
                        }
                        markdown.setMarkdown(this, release.body ?: "")
                    })
                    setCheck(activity.getString(R.string.dont_show_again, version), false) {
                        if (it) PrefManager.setCustomVal("dont_ask_for_update_$version", true)
                    }
                    setPositiveButton(activity.getString(R.string.lets_go)) {
                        val apk = pickApk(release.assets.orEmpty().map { a -> a.browserDownloadURL })
                        if (apk != null) activity.downloadUpdate(version, apk)
                        else openLinkInBrowser(release.htmlUrl)
                        dismiss()
                    }
                    setNegativeButton(activity.getString(R.string.cope)) { dismiss() }
                    show(activity.supportFragmentManager, "dialog")
                }
            }
        }
    }

    /**
     * The latest published release, always fetched from the network: the shared `client`
     * caches responses for hours, which made "Check for updates now" keep answering with
     * the release that was current when it first asked.
     */
    private suspend fun latestRelease(repo: String): GithubResponse = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", defaultHeaders["User-Agent"] ?: "Kiwami")
            .cacheControl(CacheControl.FORCE_NETWORK)
            .build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("GitHub answered HTTP ${response.code}")
            Mapper.json.decodeFromString(GithubResponse.serializer(), response.body.string())
        }
    }

    /** True when [latest] is a higher x.y.z than [current]; build suffixes like "-alpha" are ignored. */
    internal fun isNewer(latest: String, current: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** The APK built for this phone's CPU, else the universal one. */
    internal fun pickApk(urls: List<String>, abis: Array<String> = Build.SUPPORTED_ABIS): String? {
        val apks = urls.filter { it.endsWith(".apk") }
        for (abi in abis) apks.firstOrNull { it.contains(abi) }?.let { return it }
        return apks.firstOrNull { it.contains("universal") } ?: apks.firstOrNull()
    }

    /**
     * Downloads the APK into the app's own external files folder (no storage permission
     * needed on any Android version) and installs it when done. The completion receiver
     * lives on the application context so it still fires after the screen that started the
     * download is gone, and a "tap to install" notification covers the case where Android
     * refuses to open the installer because Kiwami is in the background.
     */
    private fun Activity.downloadUpdate(version: String, url: String) {
        val app = applicationContext
        val dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (dir == null) {
            openLinkInBrowser(url)
            return
        }
        val target = File(dir, "Kiwami-$version.apk")
        target.delete() // DownloadManager would otherwise save to "Kiwami-x.y.z-1.apk".
        toast(getString(R.string.downloading_update, version))
        val downloadManager = app.getSystemService<DownloadManager>()!!
        val request = DownloadManager.Request(Uri.parse(url))
            .setMimeType("application/vnd.android.package-archive")
            .setTitle("Downloading Kiwami $version")
            .setDestinationUri(Uri.fromFile(target))
            .setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE)
            .setAllowedOverRoaming(true)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
        val id = try {
            downloadManager.enqueue(request)
        } catch (e: Exception) {
            logError(e)
            openLinkInBrowser(url)
            return
        }
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                @SuppressLint("Range")
                override fun onReceive(context: Context, intent: Intent?) {
                    val done = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) ?: -1
                    if (done != id) return
                    app.unregisterReceiver(this)
                    val ok = downloadManager.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                        c.moveToFirst() &&
                            c.getInt(c.getColumnIndex(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL
                    } ?: false
                    if (!ok || !target.exists()) {
                        Logger.log("Update download $id failed")
                        toast(app.getString(R.string.update_download_failed))
                        return
                    }
                    installApk(app, target, version)
                }
            },
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    private fun installApk(context: Context, apk: File, version: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", apk)
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            // Kiwami itself opens APKs (extensions), which would put it in an "Open with"
            // chooser next to the installer; send the update straight to the system installer.
            systemInstaller(context, this)?.let { setPackage(it) }
        }
        notifyReadyToInstall(context, install, version)
        // Android blocks activity starts from the background; then the notification is the way in.
        if (!isInForeground(context)) return
        try {
            (App.currentActivity()?.takeUnless { it.isFinishing } ?: context).startActivity(install)
        } catch (e: Exception) {
            logError(e)
        }
    }

    private fun systemInstaller(context: Context, intent: Intent): String? =
        context.packageManager.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }
            .firstOrNull { it != context.packageName && it.contains("packageinstaller") }
            ?: context.packageManager.queryIntentActivities(intent, 0)
                .map { it.activityInfo.packageName }
                .firstOrNull { it != context.packageName }

    private fun isInForeground(context: Context): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    @SuppressLint("MissingPermission") // Without notification permission it is simply not shown.
    private fun notifyReadyToInstall(context: Context, install: Intent, version: String) {
        val pending = PendingIntent.getActivity(
            context, 0, install, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_APP_UPDATE)
            .setSmallIcon(R.drawable.ic_download_24)
            .setContentTitle(context.getString(R.string.update_ready_title, version))
            .setContentText(context.getString(R.string.update_ready_text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            Logger.log("Update notification not shown: $e")
        }
    }

    private const val UPDATE_NOTIFICATION_ID = 0x4B1A

    @Serializable
    data class GithubResponse(
        @SerialName("html_url")
        val htmlUrl: String,
        @SerialName("tag_name")
        val tagName: String,
        val prerelease: Boolean,
        @SerialName("created_at")
        val createdAt: String,
        val body: String? = null,
        val assets: List<Asset>? = null
    ) {
        @Serializable
        data class Asset(
            @SerialName("browser_download_url")
            val browserDownloadURL: String
        )

        fun timeStamp(): Long {
            return dateFormat.parse(createdAt)!!.time
        }

        companion object {
            private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.getDefault())
        }
    }
}

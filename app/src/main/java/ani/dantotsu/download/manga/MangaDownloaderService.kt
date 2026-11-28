package ani.dantotsu.download.manga

import android.Manifest
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.IBinder
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import ani.dantotsu.R
import ani.dantotsu.connections.crashlytics.CrashlyticsInterface
import ani.dantotsu.download.DownloadedType
import ani.dantotsu.download.DownloadsManager
import ani.dantotsu.download.manga.enhance.ChapterEnhanceService
import ani.dantotsu.download.DownloadsManager.Companion.getSubDirectory
import ani.dantotsu.media.Media
import ani.dantotsu.media.MediaType
import ani.dantotsu.media.manga.ImageData
import ani.dantotsu.media.manga.MangaReadFragment.Companion.ACTION_DOWNLOAD_FAILED
import ani.dantotsu.media.manga.MangaReadFragment.Companion.ACTION_DOWNLOAD_FINISHED
import ani.dantotsu.media.manga.MangaReadFragment.Companion.ACTION_DOWNLOAD_PROGRESS
import ani.dantotsu.media.manga.MangaReadFragment.Companion.ACTION_DOWNLOAD_STARTED
import ani.dantotsu.media.manga.MangaReadFragment.Companion.EXTRA_CHAPTER_NUMBER
import ani.dantotsu.snackString
import ani.dantotsu.util.Logger
import ani.dantotsu.util.NumberConverter.Companion.ofLength
import com.anggrayudi.storage.file.forceDelete
import com.anggrayudi.storage.file.openOutputStream
import com.google.gson.GsonBuilder
import com.google.gson.InstanceCreator
import eu.kanade.tachiyomi.data.notification.Notifications.CHANNEL_DOWNLOADER_PROGRESS
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SChapterImpl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.net.HttpURLConnection
import java.net.URL
import java.util.Queue
import java.util.UUID
import ani.dantotsu.download.findValidName
import com.anggrayudi.storage.file.openInputStream
import java.util.concurrent.ConcurrentLinkedQueue

class MangaDownloaderService : Service() {

    private lateinit var notificationManager: NotificationManagerCompat
    private lateinit var builder: NotificationCompat.Builder
    private val downloadsManager: DownloadsManager = Injekt.get<DownloadsManager>()

    private val downloadJobs = mutableMapOf<String, Job>()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var queueJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? {
        // This is only required for bound services.
        return null
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = NotificationManagerCompat.from(this)
        builder = NotificationCompat.Builder(this, CHANNEL_DOWNLOADER_PROGRESS).apply {
            setContentTitle("Manga Download Progress")
            setSmallIcon(R.drawable.ic_download_24)
            priority = NotificationCompat.PRIORITY_DEFAULT
            setOnlyAlertOnce(true)
            setProgress(0, 0, false)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                builder.build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, builder.build())
        }
        ContextCompat.registerReceiver(
            this,
            cancelReceiver,
            IntentFilter(ACTION_CANCEL_DOWNLOAD),
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        MangaServiceDataSingleton.downloadQueue.clear()
        downloadJobs.clear()
        MangaServiceDataSingleton.isServiceRunning = false
        unregisterReceiver(cancelReceiver)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        snackString("Download started")
        if (queueJob?.isActive != true) {
            queueJob = serviceScope.launch {
                processQueue()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun processQueue() {
        while (true) {
            val task = MangaServiceDataSingleton.downloadQueue.poll() ?: return
            val job = serviceScope.launch { download(task) }
            downloadJobs[task.chapter] = job
            job.join()
            downloadJobs.remove(task.chapter)
            updateNotification()
        }
    }

    fun cancelDownload(chapter: String) {
        serviceScope.launch {
            downloadJobs.remove(chapter)?.cancel()
            MangaServiceDataSingleton.downloadQueue.removeAll { it.chapter == chapter }
            updateNotification()
        }
    }

    private fun updateNotification() {
        // Update the notification to reflect the current state of the queue
        val pendingDownloads = MangaServiceDataSingleton.downloadQueue.size
        val text = if (pendingDownloads > 0) {
            "Pending downloads: $pendingDownloads"
        } else {
            "No pending downloads"
        }
        builder.setContentText(text)
        if (ActivityCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        notificationManager.notify(NOTIFICATION_ID, builder.build())
    }

    suspend fun download(task: DownloadTask) {
        try {
            withContext(Dispatchers.IO) {
                // A failed or rate-limited page-list request reaches here as an empty list.
                // Without this guard the loop below runs zero times, the chapter folder
                // has already been wiped, and an empty chapter is recorded as downloaded.
                if (task.imageData.isEmpty()) {
                    throw Exception("${task.chapter} - No pages were found, nothing was downloaded.")
                }
                val notifi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(
                        this@MangaDownloaderService,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                } else {
                    true
                }

                broadcastDownloadStarted(task.uniqueName)
                builder.setContentText("Downloading ${task.title} - ${task.chapter}")
                if (notifi) {
                    withContext(Dispatchers.Main) {
                        notificationManager.notify(NOTIFICATION_ID, builder.build())
                    }
                }

                val baseOutputDir = getSubDirectory(
                    this@MangaDownloaderService,
                    MediaType.MANGA,
                    false,
                    task.title
                ) ?: throw Exception("Base output directory not found")
                val chapterName = task.chapter.findValidName()
                require(chapterName.isNotBlank() && !chapterName.startsWith(STAGING_PREFIX))
                val outputDir = baseOutputDir.createDirectory(temporaryName())
                    ?: error("Could not create staging directory")
                try {
                    coroutineScope {
                        val deferredMap = mutableMapOf<Int, Deferred<Unit>>()
                        var farthest = 0
                        for ((index, image) in task.imageData.withIndex()) {
                            if (deferredMap.size >= task.simultaneousDownloads) {
                                deferredMap.values.awaitAll()
                                deferredMap.clear()
                            }

                            deferredMap[index] = async(Dispatchers.IO) {
                                var bitmap: Bitmap? = null
                                var retryCount = 0

                                while (bitmap == null && retryCount < task.retries) {
                                    bitmap = image.fetchAndProcessImage(
                                        image.page,
                                        image.source
                                    )
                                    if (bitmap == null) {
                                        snackString("${task.chapter} - Retrying to download page ${index.ofLength(3)}, attempt ${retryCount + 1}.")
                                    }
                                    retryCount++
                                }

                                if (bitmap == null) {
                                    throw Exception("${task.chapter} - Unable to download all pages after $retryCount attempts. Try again.")
                                }

                                saveToDisk("${index.ofLength(3)}.jpg", outputDir, bitmap)
                                withContext(Dispatchers.Main) {
                                    farthest++
                                    builder.setProgress(task.imageData.size, farthest, false)
                                    broadcastDownloadProgress(
                                        task.uniqueName,
                                        (farthest * 100 / task.imageData.size).coerceAtMost(99)
                                    )
                                    if (notifi) notificationManager.notify(NOTIFICATION_ID, builder.build())
                                }
                            }
                        }

                        deferredMap.values.awaitAll()
                    }

                    saveMediaInfo(task, baseOutputDir)
                    ensureActive()
                    publishMangaDocument(baseOutputDir, outputDir, chapterName)
                    downloadsManager.addDownload(
                        DownloadedType(
                            task.title,
                            task.chapter,
                            MediaType.MANGA,
                            scanlator = task.scanlator,
                        )
                    )
                    broadcastDownloadFinished(task.uniqueName)
                    snackString("${task.title} - ${task.chapter} Download finished")
                    ChapterEnhanceService.onChapterDownloaded(this@MangaDownloaderService, task.title, task.chapter)
                    withContext(Dispatchers.Main) {
                        builder.setContentText("${task.title} - ${task.chapter} Download complete")
                            .setProgress(0, 0, false)
                        if (notifi) notificationManager.notify(NOTIFICATION_ID, builder.build())
                    }
                } finally {
                    if (outputDir.name?.startsWith(STAGING_PREFIX) == true) {
                        runCatching { outputDir.delete() }.onFailure { Logger.log(it) }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.log("Exception while downloading file: ${e.message}")
            snackString("Exception while downloading file: ${e.message}")
            Injekt.get<CrashlyticsInterface>().logException(e)
            broadcastDownloadFailed(task.uniqueName)
            ChapterEnhanceService.onChapterDownloadFailed(task.title, task.chapter)
        }
    }


    private fun saveToDisk(
        fileName: String,
        directory: DocumentFile,
        bitmap: Bitmap
    ) {
        val file = directory.createFile("image/jpeg", fileName)
            ?: error("Could not create $fileName")
        val output = file.openOutputStream(this, false) ?: error("Could not open $fileName")
        output.use {
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it)) {
                "Could not encode $fileName"
            }
        }
    }

    private suspend fun saveMediaInfo(task: DownloadTask, directory: DocumentFile) {
        val gson = GsonBuilder()
            .registerTypeAdapter(SChapter::class.java, InstanceCreator<SChapter> { SChapterImpl() })
            .create()
        val existing = directory.findFile("media.json")
        val readable = runCatching {
            existing?.openInputStream(this)?.bufferedReader()?.use {
                gson.fromJson(it, Media::class.java)?.manga != null
            } == true
        }.getOrDefault(false)
        if (readable) return

        val media = checkNotNull(gson.fromJson(gson.toJson(task.sourceMedia), Media::class.java))
        media.cover = media.cover?.let { downloadImage(it, directory, "cover.jpg") }
        media.banner = media.banner?.let { downloadImage(it, directory, "banner.jpg") }

        val staged = directory.createFile("application/json", temporaryName() + ".json")
            ?: error("Could not create temporary manga metadata")
        try {
            val output = staged.openOutputStream(this, false) ?: error("Could not open manga metadata")
            output.bufferedWriter(Charsets.UTF_8).use { it.write(gson.toJson(media)) }
            publishMangaDocument(directory, staged, "media.json")
        } finally {
            if (staged.name?.startsWith(STAGING_PREFIX) == true) {
                runCatching { staged.delete() }.onFailure { Logger.log(it) }
            }
        }
    }

    private fun temporaryName() = "$STAGING_PREFIX${UUID.randomUUID()}"

    private suspend fun downloadImage(url: String, directory: DocumentFile, name: String): String? =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            println("Downloading url $url")
            try {
                connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.connect()
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw Exception("Server returned HTTP ${connection.responseCode} ${connection.responseMessage}")
                }
                directory.findFile(name)?.forceDelete(this@MangaDownloaderService)
                val file =
                    directory.createFile("image/jpeg", name) ?: throw Exception("File not created")
                file.openOutputStream(this@MangaDownloaderService, false).use { output ->
                    if (output == null) throw Exception("Output stream is null")
                    connection.inputStream.use { input ->
                        input.copyTo(output)
                    }
                }
                return@withContext file.uri.toString()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MangaDownloaderService,
                        "Exception while saving ${name}: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
                null
            } finally {
                connection?.disconnect()
            }
        }

    private fun broadcastDownloadStarted(chapterNumber: String) {
        val intent = Intent(ACTION_DOWNLOAD_STARTED).apply {
            putExtra(EXTRA_CHAPTER_NUMBER, chapterNumber)
        }
        sendBroadcast(intent)
    }

    private fun broadcastDownloadFinished(chapterNumber: String) {
        val intent = Intent(ACTION_DOWNLOAD_FINISHED).apply {
            putExtra(EXTRA_CHAPTER_NUMBER, chapterNumber)
        }
        sendBroadcast(intent)
    }

    private fun broadcastDownloadFailed(chapterNumber: String) {
        val intent = Intent(ACTION_DOWNLOAD_FAILED).apply {
            putExtra(EXTRA_CHAPTER_NUMBER, chapterNumber)
        }
        sendBroadcast(intent)
    }

    private fun broadcastDownloadProgress(chapterNumber: String, progress: Int) {
        val intent = Intent(ACTION_DOWNLOAD_PROGRESS).apply {
            putExtra(EXTRA_CHAPTER_NUMBER, chapterNumber)
            putExtra("progress", progress)
        }
        sendBroadcast(intent)
    }

    private val cancelReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ACTION_CANCEL_DOWNLOAD) {
                val chapter = intent.getStringExtra(EXTRA_CHAPTER)
                chapter?.let {
                    cancelDownload(it)
                }
            }
        }
    }


    data class DownloadTask(
        val title: String,
        val chapter: String,
        val scanlator: String,
        val imageData: List<ImageData>,
        val sourceMedia: Media? = null,
        val retries: Int = 2,
        val simultaneousDownloads: Int = 2,
    ) {
        val uniqueName: String
            get() = "$chapter-$scanlator"
    }

    companion object {
        private const val NOTIFICATION_ID = 1103
        internal const val STAGING_PREFIX = ".kiwami-stage-"
        const val ACTION_CANCEL_DOWNLOAD = "action_cancel_download"
        const val EXTRA_CHAPTER = "extra_chapter"
    }
}

object MangaServiceDataSingleton {
    var imageData: List<ImageData> = listOf()
    var sourceMedia: Media? = null
    var downloadQueue: Queue<MangaDownloaderService.DownloadTask> = ConcurrentLinkedQueue()

    @Volatile
    var isServiceRunning: Boolean = false
}

internal fun publishMangaDocument(parent: DocumentFile, staged: DocumentFile, name: String) {
    val previous = parent.findFile(name)
    if (previous != null) {
        val backupName = MangaDownloaderService.STAGING_PREFIX + UUID.randomUUID() + if (previous.isFile) ".json" else ""
        check(previous.renameTo(backupName)) { "Could not preserve existing $name" }
    }
    try {
        check(staged.renameTo(name)) { "Could not publish $name" }
    } catch (e: Exception) {
        if (previous != null && !previous.renameTo(name)) {
            Logger.log("Could not restore $name after publication failure")
        }
        throw e
    }
    if (previous != null) runCatching { previous.delete() }.onFailure { Logger.log(it) }
}

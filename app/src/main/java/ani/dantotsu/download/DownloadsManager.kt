package ani.dantotsu.download

import android.content.Context
import ani.dantotsu.download.manga.isPublishedPage
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import ani.dantotsu.download.DownloadCompat.Companion.removeDownloadCompat
import ani.dantotsu.download.DownloadCompat.Companion.removeMediaCompat
import ani.dantotsu.media.Media
import ani.dantotsu.media.MediaType
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.snackString
import ani.dantotsu.util.Logger
import com.anggrayudi.storage.callback.FolderCallback
import com.anggrayudi.storage.file.deleteRecursively
import com.anggrayudi.storage.file.moveFolderTo
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.xdrop.fuzzywuzzy.FuzzySearch
import java.io.Serializable

class DownloadsManager(private val context: Context) {
    private val gson = Gson()
    private val downloadsList = java.util.concurrent.CopyOnWriteArrayList(loadDownloads())

    val mangaDownloadedTypes: List<DownloadedType>
        get() = downloadsList.filter { it.type == MediaType.MANGA }
    val animeDownloadedTypes: List<DownloadedType>
        get() = downloadsList.filter { it.type == MediaType.ANIME }
    val novelDownloadedTypes: List<DownloadedType>
        get() = downloadsList.filter { it.type == MediaType.NOVEL }

    private fun saveDownloads() {
        val jsonString = gson.toJson(downloadsList)
        PrefManager.setVal(PrefName.DownloadsKeys, jsonString)
    }

    private fun loadDownloads(): List<DownloadedType> {
        val jsonString = PrefManager.getVal(PrefName.DownloadsKeys, null as String?)
        return if (jsonString != null) {
            val type = object : TypeToken<List<DownloadedType>>() {}.type
            gson.fromJson(jsonString, type)
        } else {
            emptyList()
        }
    }

    /** Restore only published chapters. A missing index is never permission to delete a folder. */
    fun recoverMangaIndex() {
        val found = mutableListOf<DownloadedType>()
        try {
            val root = getBaseDirectory(context, MediaType.MANGA) ?: return
            val known = mangaDownloadedTypes.map { it.titleName to it.chapterName }.toHashSet()
            for (folder in root.listFiles()) {
                val title = folder.name ?: continue
                if (!folder.isDirectory) continue
                val files = folder.listFiles()
                if (files.none { it.name == "media.json" }) continue
                for (chapter in files) {
                    val name = chapter.name ?: continue
                    if (!chapter.isDirectory || name.startsWith(".") || (title to name) in known) continue
                    if (chapter.listFiles().any { it.isFile && it.name?.let(::isPublishedPage) == true }) {
                        found.add(DownloadedType(title, name, MediaType.MANGA))
                    }
                }
            }
        } catch (e: SecurityException) {
            Logger.log("Manga folder unavailable: $e")
            return
        }
        if (found.isEmpty()) return
        synchronized(this) {
            for (entry in found) {
                if (downloadsList.none { it.type == entry.type && it.titleName == entry.titleName &&
                            it.chapterName == entry.chapterName }) downloadsList.add(entry)
            }
            saveDownloads()
        }
    }

    @Synchronized
    fun addDownload(downloadedType: DownloadedType) {
        downloadsList.removeAll { it.type == downloadedType.type && it.titleName == downloadedType.titleName &&
                it.chapterName == downloadedType.chapterName }
        downloadsList.add(downloadedType)
        saveDownloads()
    }

    private val removed = kotlinx.coroutines.flow.MutableSharedFlow<Pair<Int, String>>()
    val finishedRemovals: kotlinx.coroutines.flow.SharedFlow<Pair<Int, String>> = removed

    // The reader may finish before the document provider responds.
    private val cleanupScope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    fun removeFinishedChapter(mediaId: Int, key: String, title: String, name: String, pages: Set<String>) {
        cleanupScope.launch {
            val entry = mangaDownloadedTypes.singleOrNull {
                it.titleName == title && it.chapterName == name
            } ?: return@launch
            try {
                val folder = getBaseDirectory(context, MediaType.MANGA)
                    ?.findFolder(title)?.findFolder(name) ?: error("Missing download directory")
                if (!deleteVerifiedChapter(folder, pages)) return@launch
                synchronized(this@DownloadsManager) {
                    downloadsList.removeAll { it === entry }
                    saveDownloads()
                }
                removed.emit(mediaId to key)
            } catch (e: Exception) {
                Logger.log("Could not remove finished chapter: $e")
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, ani.dantotsu.R.string.chapter_delete_failed,
                        android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun removeDownload(downloadedType: DownloadedType, toast: Boolean = true, onFinished: () -> Unit) {
        val legacyDeleted = removeDownloadCompat(context, downloadedType, toast)
        CoroutineScope(Dispatchers.IO).launch {
            val directory = getBaseDirectory(context, downloadedType.type)
                ?.findFolder(downloadedType.titleName)?.findFolder(downloadedType.chapterName)
            val deleted = directory?.deleteRecursively(context, false) ?: legacyDeleted
            if (deleted) synchronized(this@DownloadsManager) {
                downloadsList.removeAll { it.type == downloadedType.type && it.titleName == downloadedType.titleName &&
                        it.chapterName == downloadedType.chapterName }
                saveDownloads()
            }
            withContext(Dispatchers.Main) {
                if (deleted) {
                    if (toast && !legacyDeleted) snackString("Successfully deleted")
                    onFinished()
                } else if (toast) snackString("Failed to delete directory")
            }
        }
    }

    fun removeMedia(title: String, type: MediaType) {
        val legacyDeleted = removeMediaCompat(context, title, type)
        val directory = getBaseDirectory(context, type)?.findFolder(title)
        if (directory?.deleteRecursively(context, false) ?: legacyDeleted) {
            synchronized(this) {
                downloadsList.removeAll { it.titleName == title && it.type == type }
                saveDownloads()
            }
            snackString("Successfully deleted")
        } else snackString("Failed to delete directory")
    }
    fun moveDownloadsDir(
        context: Context,
        oldUri: Uri,
        newUri: Uri,
        finished: (Boolean, String) -> Unit
    ) {
        if (oldUri == newUri) {
            Logger.log("Source and destination are the same")
            finished(false, "Source and destination are the same")
            return
        }
        if (oldUri == Uri.EMPTY) {
            Logger.log("Old Uri is empty")
            finished(true, "Old Uri is empty")
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val oldBase =
                    DocumentFile.fromTreeUri(context, oldUri) ?: throw Exception("Old base is null")
                val newBase =
                    DocumentFile.fromTreeUri(context, newUri) ?: throw Exception("New base is null")
                val folder =
                    (oldBase.findFolder(BASE_LOCATION) ?: oldBase.findFolder(LEGACY_LOCATION)) ?: throw Exception("Base folder not found")
                folder.moveFolderTo(context, newBase, false, BASE_LOCATION, object :
                    FolderCallback() {
                    override fun onFailed(errorCode: ErrorCode) {
                        when (errorCode) {
                            ErrorCode.CANCELED -> finished(false, "Move canceled")
                            ErrorCode.CANNOT_CREATE_FILE_IN_TARGET -> finished(
                                false,
                                "Cannot create file in target"
                            )

                            ErrorCode.INVALID_TARGET_FOLDER -> finished(
                                true,
                                "Invalid target folder"
                            ) // seems to still work
                            ErrorCode.NO_SPACE_LEFT_ON_TARGET_PATH -> finished(
                                false,
                                "No space left on target path"
                            )

                            ErrorCode.UNKNOWN_IO_ERROR -> finished(false, "Unknown IO error")
                            ErrorCode.SOURCE_FOLDER_NOT_FOUND -> finished(
                                false,
                                "Source folder not found"
                            )

                            ErrorCode.STORAGE_PERMISSION_DENIED -> finished(
                                false,
                                "Storage permission denied"
                            )

                            ErrorCode.TARGET_FOLDER_CANNOT_HAVE_SAME_PATH_WITH_SOURCE_FOLDER -> finished(
                                false,
                                "Target folder cannot have same path with source folder"
                            )

                            else -> finished(false, "Failed to move downloads: $errorCode")
                        }
                        Logger.log("Failed to move downloads: $errorCode")
                        super.onFailed(errorCode)
                    }

                    override fun onCompleted(result: Result) {
                        finished(true, "Successfully moved downloads")
                        super.onCompleted(result)
                    }

                })

            } catch (e: Exception) {
                snackString("Error: ${e.message}")
                Logger.log("Failed to move downloads: ${e.message}")
                Logger.log(e)
                Logger.log("oldUri: $oldUri, newUri: $newUri")
                finished(false, "Failed to move downloads: ${e.message}")
                return@launch
            }
        }
    }

    fun queryDownload(downloadedType: DownloadedType): Boolean {
        return downloadsList.contains(downloadedType)
    }

    fun queryDownload(title: String, chapter: String, type: MediaType? = null): Boolean {
        return if (type == null) {
            downloadsList.any { it.titleName == title && it.chapterName == chapter }
        } else {
            downloadsList.any { it.titleName == title && it.chapterName == chapter && it.type == type }
        }
    }

    fun purgeDownloads(type: MediaType) {
        val directory = getBaseDirectory(context, type)
        if (directory?.exists() == true) {
            val deleted = directory.deleteRecursively(context, false)
            if (deleted) {
                snackString("Successfully deleted")
            } else {
                snackString("Failed to delete directory")
            }
        } else {
            snackString("Directory does not exist")
        }

        downloadsList.removeAll { it.type == type }
        saveDownloads()
    }

    companion object {
        private const val BASE_LOCATION = "Kiwami"
        private const val LEGACY_LOCATION = "ReDantotsu"
        private const val MANGA_SUB_LOCATION = "Manga"
        private const val ANIME_SUB_LOCATION = "Anime"
        private const val NOVEL_SUB_LOCATION = "Novel"


        /**
         * Get and create a base directory for the given type
         * @param context the context
         * @param type the type of media
         * @return the base directory
         */
        @Synchronized
        private fun getBaseDirectory(context: Context, type: MediaType): DocumentFile? {
            val baseDirectory = Uri.parse(PrefManager.getVal<String>(PrefName.DownloadsDir))
            if (baseDirectory == Uri.EMPTY) return null
            var base = DocumentFile.fromTreeUri(context, baseDirectory) ?: return null
            base = base.findOrRenameBaseFolder() ?: return null
            return when (type) {
                MediaType.MANGA -> {
                    base.findOrCreateFolder(MANGA_SUB_LOCATION, false)
                }

                MediaType.ANIME -> {
                    base.findOrCreateFolder(ANIME_SUB_LOCATION, false)
                }

                else -> {
                    base.findOrCreateFolder(NOVEL_SUB_LOCATION, false)
                }
            }
        }

        /**
         * Get and create a subdirectory for the given type
         * @param context the context
         * @param type the type of media
         * @param title the title of the media
         * @param chapter the chapter of the media
         * @return the subdirectory
         */
        @Synchronized
        fun getSubDirectory(
            context: Context,
            type: MediaType,
            overwrite: Boolean,
            title: String,
            chapter: String? = null
        ): DocumentFile? {
            val baseDirectory = getBaseDirectory(context, type) ?: return null
            return if (chapter != null) {
                baseDirectory.findOrCreateFolder(title, false)
                    ?.findOrCreateFolder(chapter, overwrite)
            } else {
                baseDirectory.findOrCreateFolder(title, overwrite)
            }
        }

        fun getDirSize(
            context: Context,
            type: MediaType,
            title: String,
            chapter: String? = null
        ): Long {
            val directory = getSubDirectory(context, type, false, title, chapter) ?: return 0
            var size = 0L
            directory.listFiles().forEach {
                size += it.length()
            }
            return size
        }

        fun addNoMedia(context: Context) {
            val baseDirectory = getBaseDirectory(context) ?: return
            if (baseDirectory.findFile(".nomedia") == null) {
                baseDirectory.createFile("application/octet-stream", ".nomedia")
            }
        }

        @Synchronized
        private fun getBaseDirectory(context: Context): DocumentFile? {
            val baseDirectory = Uri.parse(PrefManager.getVal<String>(PrefName.DownloadsDir))
            if (baseDirectory == Uri.EMPTY) return null
            val base = DocumentFile.fromTreeUri(context, baseDirectory) ?: return null
            return base.findOrRenameBaseFolder()
        }

        private val lock = Any()

        private fun DocumentFile.findOrCreateFolder(
            name: String, overwrite: Boolean
        ): DocumentFile? {
            val validName = name.findValidName()
            synchronized(lock) {
                return if (overwrite) {
                    findFolder(validName)?.delete()
                    createDirectory(validName)
                } else {
                    val folder = findFolder(validName)
                    folder ?: createDirectory(validName)
                }
            }
        }

        /**
         * The downloads folder. A folder left by earlier versions under the old name is renamed in
         * place (so its downloads are kept); if the rename is refused it keeps being used as is.
         */
        private fun DocumentFile.findOrRenameBaseFolder(): DocumentFile? {
            synchronized(lock) {
                findFolder(BASE_LOCATION)?.let { return it }
                val legacy = findFolder(LEGACY_LOCATION)
                    ?: return findOrCreateFolder(BASE_LOCATION, false)
                return if (legacy.renameTo(BASE_LOCATION)) findFolder(BASE_LOCATION) ?: legacy else legacy
            }
        }

        private fun DocumentFile.findFolder(name: String): DocumentFile? =
            listFiles().find { it.name == name && it.isDirectory }

        private const val RATIO_THRESHOLD = 95
        fun Media.compareName(name: String): Boolean {
            val mainName = mainName().findValidName().lowercase()
            val ratio = FuzzySearch.ratio(mainName, name.lowercase())
            return ratio > RATIO_THRESHOLD
        }

        fun String.compareName(name: String): Boolean {
            val mainName = findValidName().lowercase()
            val compareName = name.findValidName().lowercase()
            val ratio = FuzzySearch.ratio(mainName, compareName)
            return ratio > RATIO_THRESHOLD
        }
    }
}

private const val RESERVED_CHARS = "|\\?*<\":>+[]/'"
fun String?.findValidName(): String {
    return this?.replace("/", "_")?.filterNot { RESERVED_CHARS.contains(it) } ?: ""
}

data class DownloadedType(
    private val pTitle: String?,
    private val pChapter: String?,
    val type: MediaType,
    @Deprecated("use pTitle instead")
    private val title: String? = null,
    @Deprecated("use pChapter instead")
    private val chapter: String? = null,
    val scanlator: String = "Unknown"
) : Serializable {
    val titleName: String
        get() = title ?: pTitle.findValidName()
    val chapterName: String
        get() = chapter ?: pChapter.findValidName()
    val uniqueName: String
        get() = "$chapterName-${scanlator}"
}


/** Limit automatic cleanup to the exact published pages the reader opened. */
internal fun deleteVerifiedChapter(folder: DocumentFile, pages: Set<String>): Boolean {
    if (pages.isEmpty() || !folder.isDirectory || folder.name?.startsWith(".") != false) return false
    val files = folder.listFiles()
    if (files.any { !it.isFile }) return false
    val images = files.filter { isPublishedPage(it.name.orEmpty()) }
    if (images.size != pages.size || images.any { it.uri.toString() !in pages }) return false
    if (files.any { !isPublishedPage(it.name.orEmpty()) &&
            it.name !in setOf(".kiwami-enhanced", ".kiwami-enhanced.json") }) return false
    check(folder.delete()) { "Provider rejected chapter deletion" }
    return true
}

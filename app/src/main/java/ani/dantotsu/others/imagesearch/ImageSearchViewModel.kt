package ani.dantotsu.others.imagesearch

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import ani.dantotsu.client
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ImageSearchViewModel : ViewModel() {
    val searchResultLiveData: MutableLiveData<SearchResult> = MutableLiveData()

    private val url = "https://api.trace.moe/search?cutBorders&anilistInfo"

    enum class Status { LOADING, ERROR, EMPTY, READY }
    val status = MutableLiveData<Status>()
    private var selected: Uri? = null
    private var job: Job? = null

    fun analyzeImage(resolver: ContentResolver, uri: Uri? = selected) {
        if (uri == null) return
        selected = uri
        job?.cancel()
        status.value = Status.LOADING
        job = viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val request = MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("image", "image.jpg",
                            sampledJpeg(resolver, uri).toRequestBody("image/jpeg".toMediaType()))
                        .build()
                    client.post(url, requestBody = request).parsed<SearchResult>()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (result?.result == null || !result.error.isNullOrBlank()) {
                status.value = Status.ERROR
            } else {
                searchResultLiveData.value = result
                status.value = if (result.result.isEmpty()) Status.EMPTY else Status.READY
            }
        }
    }

    private fun sampledJpeg(resolver: ContentResolver, uri: Uri): ByteArray {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        require(opts.outWidth > 0 && opts.outHeight > 0)
        opts.inJustDecodeBounds = false
        opts.inSampleSize = 1
        val longest = maxOf(opts.outWidth, opts.outHeight)
        while (longest / opts.inSampleSize > 1600) opts.inSampleSize *= 2
        val bitmap = requireNotNull(resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        })
        return try {
            val out = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out))
            out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }
    @Serializable
    data class SearchResult(
        val frameCount: Long? = null,
        val error: String? = null,
        val result: List<ImageResult>? = null
    )

    @Serializable
    data class ImageResult(
        val anilist: AnilistData? = null,
        val filename: String? = null,
        @SerialName("episode") val rawEpisode: JsonElement? = null,
        val from: Double? = null,
        val to: Double? = null,
        val similarity: Double? = null,
        val video: String? = null,
        val image: String? = null
    ) {
        val episode: String?
            get() = rawEpisode?.toString()

        override fun toString(): String {
            return "$image & $video"
        }
    }

    @Serializable
    data class AnilistData(
        val id: Long? = null,
        val idMal: Long? = null,
        val title: Title? = null,
        val synonyms: List<String>? = null,
        val isAdult: Boolean? = null
    )

    @Serializable
    data class Title(
        val native: String? = null,
        val romaji: String? = null,
        val english: String? = null
    )
}
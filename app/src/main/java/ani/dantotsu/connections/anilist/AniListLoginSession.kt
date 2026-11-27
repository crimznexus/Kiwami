package ani.dantotsu.connections.anilist

import android.net.Uri
import android.os.SystemClock
import androidx.core.net.toUri
import java.util.UUID

internal object AniListLoginSession {
    private const val TIMEOUT_MS = 10 * 60 * 1000L
    private var pending: Pair<String, Long>? = null

    @Synchronized
    fun authorizationUri(): Uri {
        val state = UUID.randomUUID().toString()
        pending = state to (SystemClock.elapsedRealtime() + TIMEOUT_MS)
        return "https://anilist.co/api/v2/oauth/authorize".toUri().buildUpon()
            .appendQueryParameter("client_id", "47328")
            .appendQueryParameter("response_type", "token")
            .appendQueryParameter("state", state)
            .build()
    }

    @Synchronized
    fun acceptCallback(uri: Uri): String? {
        if (uri.scheme !in setOf("kiwami", "redantotsu") ||
            uri.encodedAuthority != "auth" || !uri.encodedPath.isNullOrEmpty() ||
            uri.encodedQuery != null
        ) return null

        val fields = Uri.Builder().scheme("https").authority("auth")
            .encodedQuery(uri.encodedFragment ?: return null).build()
        val (expectedState, expiresAt) = pending ?: return null
        if (SystemClock.elapsedRealtime() >= expiresAt ||
            fields.getQueryParameters("state").singleOrNull() != expectedState
        ) return null

        val token = fields.getQueryParameters("access_token").singleOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        pending = null
        return token
    }
}

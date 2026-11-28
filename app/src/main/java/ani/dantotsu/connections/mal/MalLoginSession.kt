package ani.dantotsu.connections.mal

import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import androidx.core.net.toUri
import java.security.SecureRandom

internal object MalLoginSession {
    private const val TIMEOUT_MS = 10 * 60 * 1000L
    private val random = SecureRandom()
    private var pending: Pending? = null

    private data class Pending(val state: String, val verifier: String, val expiresAt: Long)
    data class Exchange(val code: String, val verifier: String)

    @Synchronized
    fun authorizationUri(): Uri {
        val state = randomValue()
        val verifier = randomValue()
        pending = Pending(state, verifier, SystemClock.elapsedRealtime() + TIMEOUT_MS)
        return "https://myanimelist.net/v1/oauth2/authorize".toUri().buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", MAL.clientId)
            .appendQueryParameter("code_challenge", verifier)
            .appendQueryParameter("code_challenge_method", "plain")
            .appendQueryParameter("state", state)
            .build()
    }

    @Synchronized
    fun acceptCallback(uri: Uri): Exchange? {
        if (uri.scheme !in setOf("kiwami", "redantotsu") ||
            uri.encodedAuthority != "mal" || !uri.encodedPath.isNullOrEmpty() ||
            uri.encodedFragment != null || uri.getQueryParameters("error").isNotEmpty()
        ) return null

        val session = pending ?: return null
        if (SystemClock.elapsedRealtime() >= session.expiresAt ||
            uri.getQueryParameters("state").singleOrNull() != session.state
        ) return null

        val code = uri.getQueryParameters("code").singleOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        pending = null
        return Exchange(code, session.verifier)
    }

    private fun randomValue() = Base64.encodeToString(
        ByteArray(32).also(random::nextBytes),
        Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
    )
}

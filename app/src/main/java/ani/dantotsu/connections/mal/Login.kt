package ani.dantotsu.connections.mal

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import ani.dantotsu.R
import ani.dantotsu.client
import ani.dantotsu.snackString
import ani.dantotsu.startMainActivity
import ani.dantotsu.themes.ThemeManager
import ani.dantotsu.util.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Login : AppCompatActivity() {
    private var exchanging = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager(this).applyTheme()
        handleCallback(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCallback(intent)
    }

    private fun handleCallback(intent: Intent?) {
        if (exchanging) return
        val exchange = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data
            ?.let(MalLoginSession::acceptCallback)
        if (exchange == null) {
            finish()
            return
        }

        exchanging = true
        snackString(getString(R.string.logging_in_mal))
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val response = client.post(
                        "https://myanimelist.net/v1/oauth2/token",
                        data = mapOf(
                            "client_id" to MAL.clientId,
                            "code" to exchange.code,
                            "code_verifier" to exchange.verifier,
                            "grant_type" to "authorization_code"
                        )
                    ).parsed<MAL.ResponseToken>()
                    MAL.saveResponse(response)
                    MAL.token = response.accessToken
                    MAL.query.getUserData()
                }
                startMainActivity(this@Login)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Logger.log("MyAnimeList authorization exchange failed")
                finish()
            }
        }
    }
}

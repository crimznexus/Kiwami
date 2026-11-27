package ani.dantotsu.connections.anilist

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import ani.dantotsu.settings.saving.PrefManager
import ani.dantotsu.settings.saving.PrefName
import ani.dantotsu.startMainActivity
import ani.dantotsu.themes.ThemeManager
import ani.dantotsu.util.Logger

class Login : AppCompatActivity() {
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
        val token = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data
            ?.let(AniListLoginSession::acceptCallback)
        if (token == null) {
            finish()
            return
        }

        try {
            PrefManager.setVal(PrefName.AnilistToken, token)
        } catch (_: Exception) {
            Logger.log("Unable to store the AniList credential securely")
            finish()
            return
        }
        Anilist.token = token
        startMainActivity(this)
    }
}

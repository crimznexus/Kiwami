package ani.dantotsu.settings.saving

import androidx.test.ext.junit.runners.AndroidJUnit4
import ani.dantotsu.settings.saving.internal.PreferencePackager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreferencePackagerTest {
    @Test
    fun backupAcceptsOnlyKnownExportableKeysWithNativeTypes() {
        val backup = """{
            "General": {
                "OfflineView": {"type":"kotlin.Int","value":1},
                "AnimeSourcesOrder": {"type":"kotlin.String","value":"opaque-list"},
                "AnimeExtensionRepos": {"type":"java.util.HashSet","value":["https://example.org"]}
            },
            "Irrelevant":{"Selected-1":{"type":"kotlin.String","value":"opaque-cache"}},
            "Protected":{"AnilistToken":{"type":"kotlin.String","value":"fixture"}}
        }"""
        assertEquals(
            mapOf(PrefName.OfflineView to 1, PrefName.AnimeExtensionRepos to setOf("https://example.org")),
            PreferencePackager.parse(backup)
        )
    }

    @Test
    fun malformedKnownValueRejectsTheImport() {
        assertNull(PreferencePackager.parse("""{"General":{"OfflineView":{"value":"1"}}}"""))
    }
}

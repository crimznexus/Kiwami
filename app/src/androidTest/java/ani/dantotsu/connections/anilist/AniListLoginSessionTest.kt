package ani.dantotsu.connections.anilist

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AniListLoginSessionTest {
    @Test
    fun callbackMustMatchCurrentLoginAndCanOnlyBeUsedOnce() {
        val oldState = AniListLoginSession.authorizationUri().getQueryParameter("state")
        val state = AniListLoginSession.authorizationUri().getQueryParameter("state")
        assertNotEquals(oldState, state)
        assertNull(AniListLoginSession.acceptCallback(Uri.parse("kiwami://auth#access_token=test")))
        assertNull(AniListLoginSession.acceptCallback(Uri.parse("kiwami://auth#state=$oldState&access_token=test")))
        assertNull(AniListLoginSession.acceptCallback(Uri.parse("kiwami://mal#state=$state&access_token=test")))
        assertNull(AniListLoginSession.acceptCallback(Uri.parse("kiwami://auth#state=$state&access_token=a&access_token=b")))
        val valid = Uri.parse("kiwami://auth#state=$state&access_token=test%2Btoken")
        assertEquals("test+token", AniListLoginSession.acceptCallback(valid))
        assertNull(AniListLoginSession.acceptCallback(valid))
    }
}

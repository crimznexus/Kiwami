package ani.dantotsu.connections.mal

import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MalLoginSessionTest {
    @Test
    fun acceptsOnlyCurrentStateOnceOnTheExpectedRedirect() {
        val previous = MalLoginSession.authorizationUri().getQueryParameter("state")
        val request = MalLoginSession.authorizationUri()
        val state = request.getQueryParameter("state")
        assertNull(MalLoginSession.acceptCallback("kiwami://mal?code=fixture".toUri()))
        assertNull(MalLoginSession.acceptCallback("kiwami://mal?state=$previous&code=fixture".toUri()))
        assertNull(MalLoginSession.acceptCallback("kiwami://auth?state=$state&code=fixture".toUri()))
        assertNull(MalLoginSession.acceptCallback("kiwami://mal?state=$state&state=$state&code=fixture".toUri()))
        val redirect = "kiwami://mal?state=$state&code=fixture".toUri()
        val exchange = MalLoginSession.acceptCallback(redirect)
        assertEquals("fixture", exchange?.code)
        assertEquals(request.getQueryParameter("code_challenge"), exchange?.verifier)
        assertNull(MalLoginSession.acceptCallback(redirect))
    }
}

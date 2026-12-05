package app.gvoicewv.web

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies the multi-account foundation: two named WebKit profiles have independent cookie jars,
 * so several Google Voice accounts can stay signed in at once without seeing each other's session.
 */
@RunWith(AndroidJUnit4::class)
class ProfileCookieIsolationTest {

    private val profileA = "gvoice_test_a"
    private val profileB = "gvoice_test_b"
    private val url = "https://accounts.google.com"

    @After
    fun tearDown() {
        runCatching { ProfileStore.getInstance().deleteProfile(profileA) }
        runCatching { ProfileStore.getInstance().deleteProfile(profileB) }
    }

    @Test
    fun distinctProfilesHaveIsolatedCookies() {
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))

        val store = ProfileStore.getInstance()
        val cookiesA = store.getOrCreateProfile(profileA).getCookieManager()
        val cookiesB = store.getOrCreateProfile(profileB).getCookieManager()

        assertNotSame("profiles must not share a CookieManager", cookiesA, cookiesB)

        cookiesA.removeAllCookies(null)
        cookiesB.removeAllCookies(null)
        cookiesA.setCookie(url, "gv_profile=alpha; path=/")
        cookiesA.flush()
        cookiesB.setCookie(url, "gv_profile=beta; path=/")
        cookiesB.flush()

        val seenByA = cookiesA.getCookie(url).orEmpty()
        val seenByB = cookiesB.getCookie(url).orEmpty()

        assertTrue("profile A should see its own cookie", seenByA.contains("gv_profile=alpha"))
        assertFalse("profile A must not see profile B's cookie", seenByA.contains("gv_profile=beta"))
        assertTrue("profile B should see its own cookie", seenByB.contains("gv_profile=beta"))
        assertFalse("profile B must not see profile A's cookie", seenByB.contains("gv_profile=alpha"))

        cookiesA.removeAllCookies(null)
        cookiesB.removeAllCookies(null)
        assertEquals("", cookiesA.getCookie(url).orEmpty())
    }
}
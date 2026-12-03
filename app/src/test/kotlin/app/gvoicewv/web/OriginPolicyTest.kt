package app.gvoicewv.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginPolicyTest {

    @Test
    fun `voice google com urls stay in VOICE_APP`() {
        assertEquals("https://voice.google.com/landing", OriginPolicy.VOICE_HOME_URL)
        assertEquals(OriginPolicy.Destination.VOICE_APP, OriginPolicy.classify("https://voice.google.com"))
        assertEquals(OriginPolicy.Destination.VOICE_APP, OriginPolicy.classify("https://voice.google.com/"))
        assertEquals(
            OriginPolicy.Destination.VOICE_APP,
            OriginPolicy.classify("https://voice.google.com/u/0/messages"),
        )
        assertEquals(
            OriginPolicy.Destination.VOICE_APP,
            OriginPolicy.classify("https://VOICE.GOOGLE.COM/u/0/calls?a=nc,%2B15551234567"),
        )
    }

    @Test
    fun `google auth and infra hosts stay inside embedded engine`() {
        assertEquals(
            OriginPolicy.Destination.GOOGLE_AUTH_OR_INFRA,
            OriginPolicy.classify("https://accounts.google.com/v3/signin/identifier"),
        )
        assertEquals(
            OriginPolicy.Destination.GOOGLE_AUTH_OR_INFRA,
            OriginPolicy.classify("https://myaccount.google.com/security"),
        )
        assertEquals(
            OriginPolicy.Destination.GOOGLE_AUTH_OR_INFRA,
            OriginPolicy.classify("https://ssl.gstatic.com/accounts/ui/logo.png"),
        )
        assertEquals(
            OriginPolicy.Destination.GOOGLE_AUTH_OR_INFRA,
            OriginPolicy.classify("https://play.google.com/log?format=json"),
        )
        assertEquals(
            OriginPolicy.Destination.GOOGLE_AUTH_OR_INFRA,
            OriginPolicy.classify("https://workspace.google.com/products/voice/"),
        )
        assertEquals(
            OriginPolicy.Destination.GOOGLE_AUTH_OR_INFRA,
            OriginPolicy.classify("https://workspace.google.com/intl/en_us/products/voice/"),
        )
    }

    @Test
    fun `third party links and play store listings route to EXTERNAL_BROWSER`() {
        assertEquals(
            OriginPolicy.Destination.EXTERNAL_BROWSER,
            OriginPolicy.classify("https://example.com/article?id=42"),
        )
        assertEquals(
            OriginPolicy.Destination.EXTERNAL_BROWSER,
            OriginPolicy.classify("http://example.org/legacy"),
        )
        assertEquals(
            OriginPolicy.Destination.EXTERNAL_BROWSER,
            OriginPolicy.classify("https://play.google.com/store/apps/details?id=com.google.android.apps.googlevoice"),
        )
        assertEquals(
            OriginPolicy.Destination.EXTERNAL_BROWSER,
            OriginPolicy.classify("https://workspace.google.com/pricing"),
        )
    }

    @Test
    fun `system schemes route to SYSTEM_INTENT`() {
        assertEquals(OriginPolicy.Destination.SYSTEM_INTENT, OriginPolicy.classify("tel:+15551234567"))
        assertEquals(OriginPolicy.Destination.SYSTEM_INTENT, OriginPolicy.classify("smsto:5551234567"))
        assertEquals(OriginPolicy.Destination.SYSTEM_INTENT, OriginPolicy.classify("sms:+15551234567?body=hi"))
        assertEquals(OriginPolicy.Destination.SYSTEM_INTENT, OriginPolicy.classify("mailto:test@example.com"))
        assertEquals(OriginPolicy.Destination.SYSTEM_INTENT, OriginPolicy.classify("geo:37.7749,-122.4194"))
    }

    @Test
    fun `dangerous schemes and cleartext google urls are BLOCKED`() {
        assertEquals(OriginPolicy.Destination.BLOCKED, OriginPolicy.classify("javascript:alert(1)"))
        assertEquals(OriginPolicy.Destination.BLOCKED, OriginPolicy.classify("file:///etc/passwd"))
        assertEquals(OriginPolicy.Destination.BLOCKED, OriginPolicy.classify("content://com.example/provider"))
        assertEquals(OriginPolicy.Destination.BLOCKED, OriginPolicy.classify("intent://scan/#Intent;end"))
        assertEquals(OriginPolicy.Destination.BLOCKED, OriginPolicy.classify("http://voice.google.com/"))
        assertEquals(OriginPolicy.Destination.BLOCKED, OriginPolicy.classify("http://accounts.google.com/ServiceLogin"))
        assertEquals(OriginPolicy.Destination.BLOCKED, OriginPolicy.classify(""))
        assertEquals(OriginPolicy.Destination.BLOCKED, OriginPolicy.classify(null))
    }

    @Test
    fun `google auth rejection signals are accurately detected`() {
        assertTrue(OriginPolicy.isGoogleAuthRejection("https://accounts.google.com/v3/signin/identifier", statusCode = 403))
        assertTrue(OriginPolicy.isGoogleAuthRejection("https://accounts.google.com/signin/rejected?dsh=123"))
        assertTrue(
            OriginPolicy.isGoogleAuthRejection(
                "https://accounts.google.com/ServiceLogin?error=disallowed_useragent",
            ),
        )
        assertFalse(OriginPolicy.isGoogleAuthRejection("https://accounts.google.com/v3/signin/identifier", statusCode = 200))
        assertFalse(OriginPolicy.isGoogleAuthRejection("https://voice.google.com/u/0/messages", statusCode = 403))
    }

    @Test
    fun `www google com only allows auth and recaptcha paths inside engine`() {
        assertEquals(
            OriginPolicy.Destination.GOOGLE_AUTH_OR_INFRA,
            OriginPolicy.classify("https://www.google.com/recaptcha/api2/anchor"),
        )
        assertEquals(
            OriginPolicy.Destination.GOOGLE_AUTH_OR_INFRA,
            OriginPolicy.classify("https://www.google.com/accounts/SetOSID"),
        )
        assertEquals(
            OriginPolicy.Destination.EXTERNAL_BROWSER,
            OriginPolicy.classify("https://www.google.com/maps/place/Seattle"),
        )
        assertEquals(
            OriginPolicy.Destination.EXTERNAL_BROWSER,
            OriginPolicy.classify("https://www.google.com/search?q=gvoice"),
        )
        assertEquals(
            OriginPolicy.Destination.EXTERNAL_BROWSER,
            OriginPolicy.classify("https://www.google.com/url?q=https%3A%2F%2Fexample.com"),
        )
        assertEquals(
            OriginPolicy.Destination.EXTERNAL_BROWSER,
            OriginPolicy.classify("https://contacts.google.com/"),
        )
        assertEquals(
            OriginPolicy.Destination.EXTERNAL_BROWSER,
            OriginPolicy.classify("https://support.google.com/voice"),
        )
    }

    @Test
    fun `unwrapGoogleRedirect decodes safe http targets and rejects smuggled schemes`() {
        assertEquals(
            "https://example.com/path?a=1",
            OriginPolicy.unwrapGoogleRedirect(
                "https://www.google.com/url?q=https%3A%2F%2Fexample.com%2Fpath%3Fa%3D1&sa=D",
            ),
        )
        assertEquals(
            "https://example.com/unchanged",
            OriginPolicy.unwrapGoogleRedirect("https://example.com/unchanged"),
        )
        val smuggled = "https://www.google.com/url?q=javascript%3Aalert(1)"
        assertEquals(smuggled, OriginPolicy.unwrapGoogleRedirect(smuggled))
    }

    @Test
    fun `hasMeaningfulBackHistory ignores initial landing and auth redirects`() {
        val initialAuthStack = listOf(
            "https://voice.google.com/landing",
            "https://accounts.google.com/v3/signin/identifier",
            "https://voice.google.com/u/0/calls",
        )
        assertFalse(OriginPolicy.hasMeaningfulBackHistory(initialAuthStack, currentIndex = 2))

        val threadDrillDownStack = listOf(
            "https://voice.google.com/landing",
            "https://voice.google.com/u/0/messages",
            "https://voice.google.com/u/0/messages?itemId=123",
        )
        assertTrue(OriginPolicy.hasMeaningfulBackHistory(threadDrillDownStack, currentIndex = 2))
        assertFalse(OriginPolicy.hasMeaningfulBackHistory(threadDrillDownStack, currentIndex = 1))
    }

    @Test
    fun `shouldAttachGoogleCookies only allows https protected Google domains`() {
        assertTrue(OriginPolicy.shouldAttachGoogleCookies("https://voice.google.com/u/0/voicemail/audio"))
        assertTrue(OriginPolicy.shouldAttachGoogleCookies("https://lh3.googleusercontent.com/attachment"))
        assertTrue(OriginPolicy.shouldAttachGoogleCookies("https://accounts.google.com/download"))
        assertTrue(OriginPolicy.shouldAttachGoogleCookies("https://ssl.gstatic.com/asset.mp3"))

        assertFalse(OriginPolicy.shouldAttachGoogleCookies("http://voice.google.com/u/0/voicemail/audio"))
        assertFalse(OriginPolicy.shouldAttachGoogleCookies("https://example.com/file.mp3"))
        assertFalse(OriginPolicy.shouldAttachGoogleCookies("https://google.com.evil.com/file.mp3"))
        assertFalse(OriginPolicy.shouldAttachGoogleCookies("blob:https://voice.google.com/123"))
        assertFalse(OriginPolicy.shouldAttachGoogleCookies(""))
        assertFalse(OriginPolicy.shouldAttachGoogleCookies(null))
    }
}

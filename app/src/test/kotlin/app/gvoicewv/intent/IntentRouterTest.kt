package app.gvoicewv.intent

import app.gvoicewv.web.OriginPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IntentRouterTest {

    @Test
    fun `dial tel intent normalizes number and builds google voice call url`() {
        val route = IntentRouter.route(
            action = IntentRouter.ACTION_DIAL,
            dataUri = "tel:+1 (555) 123-4567",
            sharedText = null,
        )
        assertEquals(
            InboundRoute.Dial(
                phoneNumber = "+15551234567",
                targetUrl = "https://voice.google.com/u/0/calls?a=nc,%2B15551234567",
            ),
            route,
        )
    }

    @Test
    fun `empty tel uri falls back to default home route`() {
        val route = IntentRouter.route(
            action = IntentRouter.ACTION_DIAL,
            dataUri = "tel:   ",
            sharedText = null,
        )
        assertEquals(InboundRoute.Default, route)
    }

    @Test
    fun `smsto intent extracts recipient and body`() {
        val route = IntentRouter.route(
            action = IntentRouter.ACTION_SENDTO,
            dataUri = "smsto:+15551234567?body=Hello%20World",
            sharedText = null,
        )
        assertEquals(
            InboundRoute.ComposeMessage(
                recipient = "+15551234567",
                body = "Hello World",
                targetUrl = "https://voice.google.com/u/0/messages",
                clipboardPrefill = "Hello World",
            ),
            route,
        )
    }

    @Test
    fun `sms intent without body uses recipient for clipboard prefill`() {
        val route = IntentRouter.route(
            action = IntentRouter.ACTION_VIEW,
            dataUri = "sms:5551234567",
            sharedText = null,
        )
        assertEquals(
            InboundRoute.ComposeMessage(
                recipient = "5551234567",
                body = null,
                targetUrl = "https://voice.google.com/u/0/messages",
                clipboardPrefill = "5551234567",
            ),
            route,
        )
    }

    @Test
    fun `share text intent opens messages with shared text prefill`() {
        val route = IntentRouter.route(
            action = IntentRouter.ACTION_SEND,
            dataUri = null,
            sharedText = "Check out this link: https://example.com",
        )
        val compose = route as InboundRoute.ComposeMessage
        assertNull(compose.recipient)
        assertEquals("Check out this link: https://example.com", compose.body)
        assertEquals("https://voice.google.com/u/0/messages", compose.targetUrl)
        assertEquals("Check out this link: https://example.com", compose.clipboardPrefill)
    }

    @Test
    fun `main launcher intent returns default route`() {
        val route = IntentRouter.route(
            action = "android.intent.action.MAIN",
            dataUri = null,
            sharedText = null,
        )
        assertEquals(InboundRoute.Default, route)
        assertEquals(OriginPolicy.VOICE_HOME_URL, InboundRoute.Default.TARGET_URL)
    }

    @Test
    fun `launcher shortcut actions route directly to google voice sections`() {
        assertEquals(
            InboundRoute.OpenSection("https://voice.google.com/u/0/calls"),
            IntentRouter.route(IntentRouter.ACTION_SHORTCUT_CALLS, null, null),
        )
        assertEquals(
            InboundRoute.OpenSection("https://voice.google.com/u/0/messages"),
            IntentRouter.route(IntentRouter.ACTION_SHORTCUT_MESSAGES, null, null),
        )
        assertEquals(
            InboundRoute.OpenSection("https://voice.google.com/u/0/voicemail"),
            IntentRouter.route(IntentRouter.ACTION_SHORTCUT_VOICEMAIL, null, null),
        )
    }
}

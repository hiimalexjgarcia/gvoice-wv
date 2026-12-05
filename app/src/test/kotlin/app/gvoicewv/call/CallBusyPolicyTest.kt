package app.gvoicewv.call

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallBusyPolicyTest {

    @Test
    fun `idle allows any incoming account`() {
        assertFalse(CallBusyPolicy.shouldAutoDecline(false, false, null, "a1"))
    }

    @Test
    fun `busy on another account auto declines`() {
        assertTrue(CallBusyPolicy.shouldAutoDecline(true, false, "a1", "a2"))
        assertTrue(CallBusyPolicy.shouldAutoDecline(false, true, "a1", "a2"))
    }

    @Test
    fun `same account is allowed through`() {
        assertFalse(CallBusyPolicy.shouldAutoDecline(true, false, "a1", "a1"))
        assertFalse(CallBusyPolicy.shouldAutoDecline(false, true, "a1", "a1"))
    }

    @Test
    fun `busy with unknown owner does not block`() {
        assertFalse(CallBusyPolicy.shouldAutoDecline(true, false, null, "a2"))
    }
}
package app.gvoicewv.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallModelsTest {

    @Test
    fun `selectDefaultRoute prioritizes bluetooth then wired headset then earpiece then speaker`() {
        assertEquals(
            CallAudioRoute.BLUETOOTH,
            CallAudioRoutePolicy.selectDefaultRoute(
                setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER, CallAudioRoute.WIRED_HEADSET, CallAudioRoute.BLUETOOTH),
            ),
        )
        assertEquals(
            CallAudioRoute.WIRED_HEADSET,
            CallAudioRoutePolicy.selectDefaultRoute(
                setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER, CallAudioRoute.WIRED_HEADSET),
            ),
        )
        assertEquals(
            CallAudioRoute.EARPIECE,
            CallAudioRoutePolicy.selectDefaultRoute(
                setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
            ),
        )
        assertEquals(
            CallAudioRoute.SPEAKER,
            CallAudioRoutePolicy.selectDefaultRoute(setOf(CallAudioRoute.SPEAKER)),
        )
    }

    @Test
    fun `nextToggleRoute switches between speaker and highest-priority non-speaker route`() {
        val routesWithBt = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER, CallAudioRoute.BLUETOOTH)
        assertEquals(
            CallAudioRoute.SPEAKER,
            CallAudioRoutePolicy.nextToggleRoute(CallAudioRoute.BLUETOOTH, routesWithBt),
        )
        assertEquals(
            CallAudioRoute.BLUETOOTH,
            CallAudioRoutePolicy.nextToggleRoute(CallAudioRoute.SPEAKER, routesWithBt),
        )

        val phoneRoutes = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER)
        assertEquals(
            CallAudioRoute.SPEAKER,
            CallAudioRoutePolicy.nextToggleRoute(CallAudioRoute.EARPIECE, phoneRoutes),
        )
        assertEquals(
            CallAudioRoute.EARPIECE,
            CallAudioRoutePolicy.nextToggleRoute(CallAudioRoute.SPEAKER, phoneRoutes),
        )
    }

    @Test
    fun `proximity screen-off is enabled only when call is active and routed to earpiece`() {
        assertTrue(CallAudioRoutePolicy.shouldEnableProximityScreenOff(isCallActive = true, activeRoute = CallAudioRoute.EARPIECE))
        assertFalse(CallAudioRoutePolicy.shouldEnableProximityScreenOff(isCallActive = true, activeRoute = CallAudioRoute.SPEAKER))
        assertFalse(CallAudioRoutePolicy.shouldEnableProximityScreenOff(isCallActive = true, activeRoute = CallAudioRoute.BLUETOOTH))
        assertFalse(CallAudioRoutePolicy.shouldEnableProximityScreenOff(isCallActive = true, activeRoute = CallAudioRoute.WIRED_HEADSET))
        assertFalse(CallAudioRoutePolicy.shouldEnableProximityScreenOff(isCallActive = false, activeRoute = CallAudioRoute.EARPIECE))
    }

    @Test
    fun `CallBridgeParser parses call_started and call_ended and rejects invalid payloads`() {
        assertEquals(
            CallBridgeAction.CallStarted,
            CallBridgeParser.parse("""{"type":"call_started"}"""),
        )
        assertEquals(
            CallBridgeAction.CallEnded,
            CallBridgeParser.parse("""{"type":"call_ended","extra":123}"""),
        )
        assertEquals(
            CallBridgeAction.IncomingCallStarted(
                callerTitle = "Jane Doe",
                callerSubtitle = "(555) 010-1234",
            ),
            CallBridgeParser.parse(
                """{"type":"incoming_call_started","callerTitle":" Jane Doe ","callerSubtitle":" (555) 010-1234 "}""",
            ),
        )
        assertEquals(
            CallBridgeAction.IncomingCallStarted(
                callerTitle = "Incoming call",
                callerSubtitle = "",
            ),
            CallBridgeParser.parse("""{"type":"incoming_call_started","callerTitle":"   "}"""),
        )
        assertEquals(
            CallBridgeAction.IncomingCallStarted(
                callerTitle = "A".repeat(160),
                callerSubtitle = "B".repeat(160),
            ),
            CallBridgeParser.parse(
                """{"type":"incoming_call_started","callerTitle":"${"A".repeat(200)}","callerSubtitle":"${"B".repeat(200)}"}""",
            ),
        )
        assertEquals(
            CallBridgeAction.IncomingCallEnded,
            CallBridgeParser.parse("""{"type":"incoming_call_ended"}"""),
        )
        assertNull(CallBridgeParser.parse(""))
        assertNull(CallBridgeParser.parse("not json"))
        assertNull(CallBridgeParser.parse("""{"type":"other"}"""))
        assertNull(CallBridgeParser.parse("""{"type":"call_started"} trailing"""))
        assertNull(CallBridgeParser.parse("x".repeat(5000)))
    }
}

package app.gvoicewv.intent

import android.content.pm.ShortcutManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShortcutsTest {

    @Test
    fun manifestShortcutsAreEnabledAndRouteToExpectedVoiceSections() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val shortcutManager = context.getSystemService(ShortcutManager::class.java)
        assertNotNull("Expected ShortcutManager system service", shortcutManager)

        val shortcutsById = shortcutManager!!.manifestShortcuts.associateBy { it.id }
        val expectedRoutes = mapOf(
            "shortcut_calls" to "https://voice.google.com/u/0/calls",
            "shortcut_messages" to "https://voice.google.com/u/0/messages",
            "shortcut_voicemail" to "https://voice.google.com/u/0/voicemail",
        )

        expectedRoutes.forEach { (shortcutId, expectedUrl) ->
            val info = shortcutsById[shortcutId]
            assertNotNull("Expected static manifest shortcut $shortcutId", info)
            assertTrue("Expected shortcut $shortcutId to be enabled", info!!.isEnabled)
            val intent = info.intent
            assertNotNull("Expected shortcut $shortcutId to define an intent", intent)
            assertEquals(
                InboundRoute.OpenSection(expectedUrl),
                IntentRouter.route(intent!!.action, intent.dataString, null),
            )
        }
    }
}

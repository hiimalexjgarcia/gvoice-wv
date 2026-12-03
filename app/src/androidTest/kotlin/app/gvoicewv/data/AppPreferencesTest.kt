package app.gvoicewv.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppPreferencesTest {

    private lateinit var preferences: AppPreferences

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        preferences = AppPreferences(context)
    }

    @After
    fun tearDown() = runBlocking {
        preferences.setLayoutMode(LayoutMode.MOBILE_OPTIMIZED)
        preferences.setThemeMode(ThemeMode.SYSTEM)
        preferences.setBackgroundNotifications(true)
    }

    @Test
    fun settingsRoundTripThroughDataStore() = runBlocking {
        preferences.setLayoutMode(LayoutMode.DESKTOP_WIDE)
        preferences.setThemeMode(ThemeMode.DARK)
        preferences.setBackgroundNotifications(false)

        val updated = preferences.settings.first()
        assertEquals(LayoutMode.DESKTOP_WIDE, updated.layoutMode)
        assertEquals(ThemeMode.DARK, updated.themeMode)
        assertFalse(updated.backgroundNotifications)

        preferences.setLayoutMode(LayoutMode.MOBILE_OPTIMIZED)
        preferences.setThemeMode(ThemeMode.SYSTEM)
        preferences.setBackgroundNotifications(true)

        val restored = preferences.settings.first()
        assertEquals(LayoutMode.MOBILE_OPTIMIZED, restored.layoutMode)
        assertEquals(ThemeMode.SYSTEM, restored.themeMode)
        assertTrue(restored.backgroundNotifications)
    }
}

package app.gvoicewv.web

import app.gvoicewv.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeSyncTest {

    @Test
    fun `toJsThemeMode maps enum values to expected strings`() {
        assertEquals("system", SystemWebViewEngine.toJsThemeMode(ThemeMode.SYSTEM))
        assertEquals("light", SystemWebViewEngine.toJsThemeMode(ThemeMode.LIGHT))
        assertEquals("dark", SystemWebViewEngine.toJsThemeMode(ThemeMode.DARK))
    }

    @Test
    fun `buildThemeApplyJsCall generates valid JS payload for dark light and system`() {
        assertEquals(
            "window.__gvoiceWvDesiredTheme={mode:\"dark\",dark:true};window.__gvoiceWvApplyTheme?.(\"dark\",true);",
            SystemWebViewEngine.buildThemeApplyJsCall(ThemeMode.DARK, effectiveDark = true),
        )
        assertEquals(
            "window.__gvoiceWvDesiredTheme={mode:\"light\",dark:false};window.__gvoiceWvApplyTheme?.(\"light\",false);",
            SystemWebViewEngine.buildThemeApplyJsCall(ThemeMode.LIGHT, effectiveDark = false),
        )
        assertEquals(
            "window.__gvoiceWvDesiredTheme={mode:\"system\",dark:true};window.__gvoiceWvApplyTheme?.(\"system\",true);",
            SystemWebViewEngine.buildThemeApplyJsCall(ThemeMode.SYSTEM, effectiveDark = true),
        )
    }
}

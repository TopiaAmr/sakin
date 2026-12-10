package app.sakin.launcher.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {
    @Test fun defaultsAreTodaysBehaviour() {
        val d = SettingsValues.from(emptyMap<String, Any>())
        assertEquals(SettingsValues(), d)
        assertFalse(d.homeAppsVisible) // Home is clean by default
        assertTrue(d.quickActions && d.nextMeeting && d.today && d.livingBackground && d.reminders)
        assertTrue(d.voiceCapture && d.aiCategorisation && d.contactsInSearch && d.mapsInSearch)
        assertTrue(d.expensesPage && d.transactionNotifications && d.aiTodayPage && d.useGpu)
        assertFalse(d.quickActionLabels)
        assertEquals(ThemeMode.SYSTEM, d.theme)
    }

    @Test fun readsStoredValuesAndKeepsExistingKeys() {
        val v = SettingsValues.from(mapOf(
            "home_apps_visible" to true, "living_bg" to false, "reminders_enabled" to false,
            "theme_mode" to "DARK", "force_cpu" to true,
        ))
        assertTrue(v.homeAppsVisible); assertFalse(v.livingBackground); assertFalse(v.reminders)
        assertEquals(ThemeMode.DARK, v.theme)
        assertFalse(v.useGpu)
    }

    @Test fun wrongTypesAndUnknownThemeFallBack() {
        val v = SettingsValues.from(mapOf("living_bg" to "no", "page_expenses" to 1, "theme_mode" to "PINK", "reminders_enabled" to null))
        assertTrue(v.livingBackground); assertTrue(v.expensesPage); assertTrue(v.reminders)
        assertEquals(ThemeMode.SYSTEM, v.theme)
        assertEquals(ThemeMode.SYSTEM, ThemeMode.parse(null))
    }

    @Test fun gpuFailureTurnsUseGpuOff() {
        assertFalse(SettingsValues.from(mapOf("gpu_failed" to true)).useGpu)
    }

    @Test fun themeResolve() {
        assertTrue(ThemeMode.SYSTEM.resolve(true)); assertFalse(ThemeMode.SYSTEM.resolve(false))
        assertFalse(ThemeMode.LIGHT.resolve(true)); assertTrue(ThemeMode.DARK.resolve(false))
    }

    @Test fun pagesFollowToggles() {
        assertEquals(listOf(Page.EXPENSES, Page.INBOX, Page.HOME, Page.FEED), Pages.visible(true, true))
        assertEquals(listOf(Page.INBOX, Page.HOME, Page.FEED), Pages.visible(false, true))
        assertEquals(listOf(Page.EXPENSES, Page.INBOX, Page.HOME), Pages.visible(true, false))
        val bare = Pages.visible(false, false)
        assertEquals(listOf(Page.INBOX, Page.HOME), bare)
        assertEquals(1, bare.indexOf(Page.HOME))
    }

    @Test fun sectionParse() {
        assertEquals(SettingsSection.ANIMATION, SettingsSection.parse("ANIMATION"))
        assertEquals(null, SettingsSection.parse("nope"))
    }
}

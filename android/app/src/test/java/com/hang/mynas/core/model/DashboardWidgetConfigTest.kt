package com.hang.mynas.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardWidgetConfigTest {
    @Test
    fun `default settings keep full catalog order with five enabled widgets`() {
        val defaults = DEFAULT_DASHBOARD_WIDGET_SETTINGS
        assertEquals(DashboardWidget.entries.toList(), defaults.map { it.widget })
        assertEquals(
            listOf(
                DashboardWidget.MONITOR,
                DashboardWidget.BACKUP,
                DashboardWidget.FILES,
                DashboardWidget.PHOTOS,
                DashboardWidget.DOWNLOADS,
                DashboardWidget.NAS_ADMIN,
                DashboardWidget.SETTINGS,
            ),
            enabledDashboardWidgets(defaults),
        )
    }

    @Test
    fun `parse restores stored order and on off flags`() {
        val raw = "PHOTOS:1,FILES:0,CHAT:1,DOWNLOADS:0,NAS_ADMIN:1,SETTINGS:1,CONTAINERS:0,VMS:0,MONITOR:0,BACKUP:1"
        val parsed = parseDashboardWidgets(raw)
        assertEquals(
            listOf(DashboardWidget.PHOTOS, DashboardWidget.FILES, DashboardWidget.CHAT, DashboardWidget.DOWNLOADS),
            parsed.take(4).map { it.widget },
        )
        assertEquals(listOf(DashboardWidget.PHOTOS, DashboardWidget.CHAT, DashboardWidget.NAS_ADMIN, DashboardWidget.SETTINGS, DashboardWidget.BACKUP), enabledDashboardWidgets(parsed))
        assertEquals(raw, serializeDashboardWidgets(parsed))
    }

    @Test
    fun `parse drops unknown entries and appends missing widgets with defaults`() {
        val parsed = parseDashboardWidgets("UNKNOWN:1,FILES:1,FILES:0")
        assertEquals(DashboardWidget.FILES, parsed.first().widget)
        assertEquals(DashboardWidget.entries.size, parsed.size)
        assertEquals(DashboardWidget.entries.filter { it != DashboardWidget.FILES }, parsed.drop(1).map { it.widget })
        assertTrue(parsed.first().enabled)
    }

    @Test
    fun `sanitize keeps order changes and a single entry per widget`() {
        val current = DEFAULT_DASHBOARD_WIDGET_SETTINGS.toMutableList()
        val last = current.removeAt(current.lastIndex)
        current.add(0, last)
        val sanitized = sanitizeDashboardWidgets(current + current.take(2))
        assertEquals(DashboardWidget.entries.size, sanitized.size)
        assertEquals(DashboardWidget.VMS, sanitized.first().widget)
        assertEquals(DashboardWidget.entries.size, sanitized.distinctBy { it.widget }.size)
    }

    @Test
    fun `disabling every widget leaves home empty`() {
        val allOff = DEFAULT_DASHBOARD_WIDGET_SETTINGS.map { it.copy(enabled = false) }
        assertEquals(emptyList<DashboardWidget>(), enabledDashboardWidgets(sanitizeDashboardWidgets(allOff)))
        assertEquals(DashboardWidget.entries.size, sanitizeDashboardWidgets(allOff).size)
    }
}

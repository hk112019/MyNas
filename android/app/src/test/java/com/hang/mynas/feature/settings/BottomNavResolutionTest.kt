package com.hang.mynas.feature.settings

import com.hang.mynas.core.model.WorkspaceSection
import org.junit.Assert.assertEquals
import org.junit.Test

class BottomNavResolutionTest {
    @Test
    fun `default bottom nav keeps four personal tabs without the removed Monitor tab`() {
        val allowed = listOf(
            WorkspaceSection.DASHBOARD,
            WorkspaceSection.FILES,
            WorkspaceSection.PHOTOS,
            WorkspaceSection.CHAT,
            WorkspaceSection.DOWNLOADS,
            WorkspaceSection.NAS_ADMIN,
        )
        val resolved = resolvePrimaryBottomTabs(DEFAULT_BOTTOM_NAV_TABS, allowed)
        assertEquals(
            listOf(
                WorkspaceSection.DASHBOARD,
                WorkspaceSection.FILES,
                WorkspaceSection.PHOTOS,
                WorkspaceSection.DOWNLOADS,
            ),
            resolved,
        )
    }

    @Test
    fun `user-added bottom tabs respect NAS permissions and order up to 4`() {
        val allowed = listOf(
            WorkspaceSection.FILES,
            WorkspaceSection.CHAT,
            WorkspaceSection.NAS_ADMIN,
        )
        val preferred = listOf(
            WorkspaceSection.FILES,
            WorkspaceSection.PHOTOS, // 无权限，应过滤
            WorkspaceSection.CHAT,
            WorkspaceSection.NAS_ADMIN,
        )
        val resolved = resolvePrimaryBottomTabs(preferred, allowed)
        assertEquals(
            listOf(WorkspaceSection.FILES, WorkspaceSection.CHAT, WorkspaceSection.NAS_ADMIN),
            resolved,
        )
    }

    @Test
    fun `bottom nav allows five custom tabs for the personal layout`() {
        val allowed = listOf(
            WorkspaceSection.DASHBOARD,
            WorkspaceSection.FILES,
            WorkspaceSection.PHOTOS,
            WorkspaceSection.CHAT,
            WorkspaceSection.DOWNLOADS,
            WorkspaceSection.NAS_ADMIN,
        )
        val preferred = listOf(
            WorkspaceSection.FILES,
            WorkspaceSection.PHOTOS,
            WorkspaceSection.CHAT,
            WorkspaceSection.DOWNLOADS,
            WorkspaceSection.NAS_ADMIN,
        )
        assertEquals(5, maxCustomBottomNavSlots(allowed.size))
        assertEquals(preferred, resolvePrimaryBottomTabs(preferred, allowed))
        assertEquals(4, maxCustomBottomNavSlots(4))
    }
}

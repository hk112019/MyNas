package com.hang.mynas.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanStashThemeTest {
    @Test
    fun `雾白与墨黑使用 Android 测试版配色`() {
        assertFalse(FogPalette.isDark)
        assertTrue(InkPalette.isDark)
        assertEquals(Color(0xFFF2F6FB), FogPalette.content)
        assertEquals(Color(0xFFDCEBFF), FogPalette.glassTint)
        assertEquals(Color(0xFF1261CD), FogPalette.accent)
        assertEquals(Color(0xFF0D1521), InkPalette.content)
        assertEquals(Color(0xFF1F2934), InkPalette.glassTint)
        assertEquals(Color(0xFF0F1318), InkPalette.previewCanvas)
        assertNotEquals(FogPalette.surface, InkPalette.surface)
    }

    @Test
    fun `强调色在页面与卡片上均满足正文对比度`() {
        for (palette in listOf(FogPalette, InkPalette)) {
            for (background in listOf(palette.content, palette.surface)) {
                val a = palette.accent.luminance()
                val b = background.luminance()
                assertTrue((maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f) >= 4.5f)
            }
        }
    }

    @Test
    fun `外观模式包含跟随系统雾白与墨黑三项`() {
        assertEquals(
            listOf(
                LanStashAppearanceMode.SYSTEM,
                LanStashAppearanceMode.FOG,
                LanStashAppearanceMode.INK,
            ),
            LanStashAppearanceMode.entries,
        )
    }
}

package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentBrandIconsTest {
    @Test
    fun gradientAssetsKeepTheirColorsAndHaveSeparateMonochromeIcons() {
        for ((id, asset) in listOf("agy" to R.drawable.ic_agent_agy_color, "gemini" to R.drawable.ic_agent_gemini_color)) {
            val brand = resolveAgentBrand(id)
            for (surface in listOf(Color.White, Color.Black)) {
                assertEquals(AgentGlyphStyle(asset, Color.Unspecified), brand.glyphStyle(surface, Color.Gray))
            }
            assertTrue(brand.monoDrawableRes != null && brand.monoDrawableRes != asset)
        }
    }

    @Test
    fun monochromeMarksUseDistinctBrandTonesOnLightAndDarkContainers() {
        val brands = listOf("codex", "claude", "cursor", "deepseek").map(::resolveAgentBrand)
        for (surface in listOf(Color.White, Color(0xFFDCE8FF), Color(0xFF1E3A6D), Color.Black)) {
            val colors = brands.map { brand ->
                val style = brand.glyphStyle(surface, Color.Gray)
                assertEquals(brand.monoDrawableRes, style.drawable)
                assertReadable(style.tint, surface)
                style.tint
            }
            assertEquals(brands.size, colors.distinct().size)
        }
    }

    @Test
    fun lowContrastDynamicSelectionFallsBackToPairedContentColor() {
        val style = resolveAgentBrand("codex").glyphStyle(Color(0xFF949494), Color.Black)
        assertEquals(Color.Black, style.tint)
    }

    @Test
    fun waitingTakesPriorityOverBrandAndGenericProvidersKeepTheirOwnLabel() {
        val agy = resolveAgentBrand("agy")
        val waiting = agy.glyphStyle(Color.Black, Color.White, waiting = true)
        assertEquals(AgentGlyphStyle(R.drawable.ic_agent_agy, SemanticColors.Amber), waiting)
        assertReadable(agy.glyphStyle(Color.White, Color.Gray, waiting = true).tint, Color.White)
        for (id in listOf("acp:codex", "acp:grokbuild", "custom")) {
            val brand = resolveAgentBrand(id)
            assertEquals(id, brand.displayName)
            assertEquals(AgentGlyphStyle(null, Color.Gray), brand.glyphStyle(Color.White, Color.Gray))
        }
    }

    @Test
    fun grokBuildKeepsCursorSessionIdentityAndRecognizesExistingTitles() {
        for (name in listOf("cursor", "cursor-agent", "Grok Build", "grokbuild", "grok-build")) {
            val brand = resolveAgentBrand(name)
            assertEquals("cursor", brand.key)
            assertEquals("Grok Build", brand.displayName)
            assertEquals(brand.displayName, brand.shortTag)
            assertEquals(R.drawable.ic_agent_cursor, brand.monoDrawableRes)
        }
        assertEquals("Demo", stripLeadingHarnessPrefix("Cursor Agent · Demo", "cursor"))
        assertEquals("Demo", stripLeadingHarnessPrefix("Grok Build · Demo", "cursor"))
    }

    private fun assertReadable(foreground: Color, background: Color) {
        val a = foreground.luminance()
        val b = background.luminance()
        assertTrue((maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f) >= 3f)
    }
}

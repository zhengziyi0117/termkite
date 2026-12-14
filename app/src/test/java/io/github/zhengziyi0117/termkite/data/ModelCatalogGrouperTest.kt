package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.ui.components.ModelOption
import io.github.zhengziyi0117.termkite.ui.components.stripLeadingHarnessPrefix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogGrouperTest {

    @Test
    fun groupsAgyEffortVariantsInLogicalOrder() {
        val raw = listOf(
            ModelOption("gemini-4-neon-high", "Gemini 4 Neon (High)", "agy models"),
            ModelOption("gemini-4-neon-xhigh", "Gemini 4 Neon (XHigh)", "agy models"),
            ModelOption("gemini-4-neon-medium", "Gemini 4 Neon (Medium)", "agy models"),
            ModelOption("gemini-4-neon-low", "Gemini 4 Neon (Low)", "agy models"),
            ModelOption("gemini-pro-orchestrator-neon", "Orchestrator (Neon)", "agy models"),
            ModelOption("claude-opus-5-5-low", "Claude Opus 5.5 (Low)", "agy models"),
            ModelOption("claude-opus-5-5-high", "Claude Opus 5.5 (High)", "agy models"),
        )

        val grouped = ModelCatalogGrouper.groupModels(raw, "agy")
        assertEquals(3, grouped.size)

        val neon = grouped[0]
        assertEquals("Gemini 4 Neon", neon.displayName)
        assertEquals("gemini", neon.brandKey)
        assertTrue(neon.hasEffortVariants)
        assertEquals(listOf("low", "medium", "high", "xhigh"), neon.variants.map { it.effortKey })
        assertTrue(ModelCatalogGrouper.isFamilySelected(neon, "Gemini 4 Neon (High)"))
        assertEquals("gemini-4-neon-low", ModelCatalogGrouper.pickBestVariant(neon, "low")?.id)
        assertEquals("gemini-4-neon-high", ModelCatalogGrouper.pickBestVariant(neon, "")?.id)

        val orch = grouped[1]
        assertFalse(orch.hasEffortVariants)
        assertEquals("Orchestrator (Neon)", orch.displayName)

        val opus = grouped[2]
        assertEquals("Claude Opus 5.5", opus.displayName)
        assertEquals("claude", opus.brandKey)
        assertEquals(listOf("low", "high"), opus.variants.map { it.effortKey })
    }

    @Test
    fun extractsEffortAndFormatsCompactHeaderWithFastBadge() {
        assertEquals("xhigh", ModelCatalogGrouper.extractEffortFromModel("gemini-4-neon-xhigh"))
        assertEquals("high", ModelCatalogGrouper.extractEffortFromModel("Gemini 4 Neon (High)"))
        assertEquals("Gemini 4 Neon · xHigh", ModelCatalogGrouper.formatCompactHeaderModel("gemini-4-neon-xhigh", "", false))
        assertEquals("gpt-6.2-sol · xHigh · Fast", ModelCatalogGrouper.formatCompactHeaderModel("gpt-6.2-sol", "xhigh", true))
        assertTrue(ModelCatalogGrouper.isFastStyleModel("claude-haiku-4-5", "Claude Haiku"))
        assertTrue(ModelCatalogGrouper.isFastStyleModel("gemini-flash-2.5", "Gemini Flash"))
        assertFalse(ModelCatalogGrouper.isFastStyleModel("claude-opus-5-5-high", "Claude Opus 5.5 (High)"))
    }

    @Test
    fun stripsRedundantHarnessPrefixFromTitleWhenBrandIconExists() {
        assertEquals("RustProject", stripLeadingHarnessPrefix("Agy · RustProject", "agy"))
        assertEquals("TermKite", stripLeadingHarnessPrefix("Antigravity · TermKite", "agy"))
        assertEquals("api-server", stripLeadingHarnessPrefix("Claude Code - api-server", "claude"))
        assertEquals("Codex", stripLeadingHarnessPrefix("Codex", "codex"))
        assertEquals("Custom · app", stripLeadingHarnessPrefix("Custom · app", "custom-tool"))
    }
}

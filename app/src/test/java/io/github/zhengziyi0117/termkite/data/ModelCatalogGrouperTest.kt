package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.ui.components.ModelOption
import io.github.zhengziyi0117.termkite.ui.components.stripLeadingHarnessPrefix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogGrouperTest {

    @Test
    fun groupsAgyEffortAndOrchestratorVariantsInLogicalOrder() {
        val raw = listOf(
            ModelOption("gemini-4-neon-high", "Gemini 4 Neon (High)", "agy models"),
            ModelOption("gemini-4-neon-xhigh", "Gemini 4 Neon (XHigh)", "agy models"),
            ModelOption("gemini-4-neon-medium", "Gemini 4 Neon (Medium)", "agy models"),
            ModelOption("gemini-4-neon-low", "Gemini 4 Neon (Low)", "agy models"),
            ModelOption("gemini-pro-orchestrator-argon", "Orchestrator (Argon)", "agy models"),
            ModelOption("gemini-pro-orchestrator-neon", "Orchestrator (Neon)", "agy models"),
            ModelOption("gemini-pro-orchestrator", "Orchestrator (Carbon)", "agy models"),
            ModelOption("claude-opus-5-5-low", "Claude Opus 5.5 (Low)", "agy models"),
            ModelOption("claude-opus-5-5-high", "Claude Opus 5.5 (High)", "agy models"),
        )

        val grouped = ModelCatalogGrouper.groupModels(raw, "agy")
        assertEquals(3, grouped.size)

        val neon = grouped[0]
        assertEquals("Gemini 4 Neon", neon.displayName)
        assertEquals("gemini", neon.brandKey)
        assertFalse(neon.isFastModel)
        assertTrue(neon.hasEffortVariants)
        assertEquals(listOf("low", "medium", "high", "xhigh"), neon.variants.map { it.effortKey })
        assertTrue(ModelCatalogGrouper.isFamilySelected(neon, "Gemini 4 Neon (High)"))
        assertEquals("gemini-4-neon-low", ModelCatalogGrouper.pickBestVariant(neon, "low")?.id)
        assertEquals("gemini-4-neon-high", ModelCatalogGrouper.pickBestVariant(neon, "")?.id)

        val orch = grouped[1]
        assertTrue(orch.isOrchestrator)
        assertFalse(orch.isFastModel)
        assertTrue(orch.hasEffortVariants)
        assertEquals("Orchestrator", orch.displayName)
        assertEquals(listOf("neon", "carbon", "argon"), orch.variants.map { it.effortKey })
        assertEquals(listOf("Neon", "Carbon", "Argon"), orch.variants.map { it.effortLabel })
        assertTrue(ModelCatalogGrouper.isFamilySelected(orch, "gemini-pro-orchestrator"))
        assertEquals("gemini-pro-orchestrator-neon", ModelCatalogGrouper.pickBestVariant(orch, "")?.id)

        val opus = grouped[2]
        assertEquals("Claude Opus 5.5", opus.displayName)
        assertEquals("claude", opus.brandKey)
        assertFalse(opus.isFastModel)
        assertEquals(listOf("low", "high"), opus.variants.map { it.effortKey })
    }

    @Test
    fun extractsEffortAndFormatsCompactHeaderWithoutFalseFastOnGemini() {
        assertEquals("xhigh", ModelCatalogGrouper.extractEffortFromModel("gemini-4-neon-xhigh"))
        assertEquals("high", ModelCatalogGrouper.extractEffortFromModel("Gemini 4 Neon (High)"))
        assertNull(ModelCatalogGrouper.extractEffortFromModel("gemini-pro-orchestrator-neon"))
        assertEquals("Gemini 4 Neon · xHigh", ModelCatalogGrouper.formatCompactHeaderModel("gemini-4-neon-xhigh", "", false))
        assertEquals("Orchestrator · Neon", ModelCatalogGrouper.formatCompactHeaderModel("gemini-pro-orchestrator-neon", "high", false))
        assertEquals("Orchestrator · Carbon", ModelCatalogGrouper.formatCompactHeaderModel("gemini-pro-orchestrator", "", false))
        assertEquals("gpt-6.2-sol · xHigh · Fast", ModelCatalogGrouper.formatCompactHeaderModel("gpt-6.2-sol", "xhigh", true))
        // Gemini contains substring "mini" — must NEVER be tagged Fast!
        assertFalse(ModelCatalogGrouper.isFastStyleModel("gemini-4-hydrogen-high", "Gemini 4 Hydrogen (High)"))
        assertFalse(ModelCatalogGrouper.isFastStyleModel("gemini-pro-orchestrator-neon", "Orchestrator (Neon)"))
        assertTrue(ModelCatalogGrouper.isFastStyleModel("gpt-4o-mini", "GPT-4o Mini"))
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

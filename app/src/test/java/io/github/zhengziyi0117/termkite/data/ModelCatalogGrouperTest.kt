package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.DiscoveredModelDto
import io.github.zhengziyi0117.termkite.ui.components.ModelOption
import io.github.zhengziyi0117.termkite.ui.components.effectiveContextPercent
import io.github.zhengziyi0117.termkite.ui.components.modelOptionsForAgent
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
        assertEquals(
            40,
            effectiveContextPercent(ChatContextInfoDto(contextTokens = 80_000, contextWindow = 200_000, contextPercent = -1)),
        )
        assertEquals(
            -1,
            effectiveContextPercent(ChatContextInfoDto(contextTokens = 0, contextWindow = 200_000, contextPercent = -1)),
        )
        assertEquals(
            72,
            effectiveContextPercent(ChatContextInfoDto(contextTokens = 80_000, contextWindow = 200_000, contextPercent = 72)),
        )
        assertEquals("Orchestrator · Neon", ModelCatalogGrouper.formatCompactHeaderModel("gemini-pro-orchestrator-neon", "high", false))
        assertEquals("Orchestrator · Carbon", ModelCatalogGrouper.formatCompactHeaderModel("gemini-pro-orchestrator", "", false))
        assertEquals("gpt-6.2-sol · xHigh · Fast", ModelCatalogGrouper.formatCompactHeaderModel("gpt-6.2-sol", "xhigh", true))
        // Only explicit fast variants match `isFastStyleModel` (never flash/mini/haiku).
        assertFalse(ModelCatalogGrouper.isFastStyleModel("gemini-4-hydrogen-high", "Gemini 4 Hydrogen (High)"))
        assertFalse(ModelCatalogGrouper.isFastStyleModel("gemini-pro-orchestrator-neon", "Orchestrator (Neon)"))
        assertFalse(ModelCatalogGrouper.isFastStyleModel("gpt-4o-mini", "GPT-4o Mini"))
        assertFalse(ModelCatalogGrouper.isFastStyleModel("claude-haiku-4-5", "Claude Haiku"))
        assertFalse(ModelCatalogGrouper.isFastStyleModel("gemini-flash-2.5", "Gemini Flash"))
        assertFalse(ModelCatalogGrouper.isFastStyleModel("claude-opus-5-5-high", "Claude Opus 5.5 (High)"))
        assertTrue(ModelCatalogGrouper.isFastStyleModel("composer-2.5-fast", "Composer 2.5 Fast"))
        assertTrue(ModelCatalogGrouper.isFastStyleModel("gpt-5.3-codex-high-fast", "Codex 5.3 High Fast"))

        // Only Cursor explicit `-fast` variants receive `isFastModel = true` on model cards.
        val cursorGrouped = ModelCatalogGrouper.groupModels(
            listOf(
                ModelOption("composer-2.5", "Composer 2.5", "cursor"),
                ModelOption("composer-2.5-fast", "Composer 2.5 Fast", "cursor"),
                ModelOption("gpt-5.3-codex-high-fast", "Codex 5.3 High Fast", "cursor"),
                ModelOption("gemini-flash-2.5", "Gemini Flash", "cursor"),
            ),
            "cursor",
        )
        assertFalse(cursorGrouped.first { it.displayName == "Composer 2.5" }.isFastModel)
        assertTrue(cursorGrouped.first { it.displayName == "Composer 2.5 Fast" }.isFastModel)
        assertTrue(cursorGrouped.first { it.displayName == "Codex 5.3 High Fast" }.isFastModel)
        assertFalse(cursorGrouped.first { it.displayName == "Gemini Flash" }.isFastModel)

        for (agent in listOf("agy", "claude", "codex")) {
            val nonCursor = ModelCatalogGrouper.groupModels(
                listOf(
                    ModelOption("composer-2.5-fast", "Composer 2.5 Fast", "test"),
                    ModelOption("gemini-flash-2.5", "Gemini Flash", "test"),
                ),
                agent,
            )
            assertTrue("Non-cursor agent $agent should not tag cards as isFastModel", nonCursor.none { it.isFastModel })
        }
    }

    @Test
    fun stripsRedundantHarnessPrefixFromTitleWhenBrandIconExists() {
        assertEquals("RustProject", stripLeadingHarnessPrefix("Agy · RustProject", "agy"))
        assertEquals("TermKite", stripLeadingHarnessPrefix("Antigravity · TermKite", "agy"))
        assertEquals("api-server", stripLeadingHarnessPrefix("Claude Code - api-server", "claude"))
        assertEquals("Codex", stripLeadingHarnessPrefix("Codex", "codex"))
        assertEquals("Custom · app", stripLeadingHarnessPrefix("Custom · app", "custom-tool"))
    }

    @Test
    fun resolvesAgyOrchestratorPlannerAndExecutorFromLiveCatalog() {
        val live = listOf(
            ModelOption("gemini-4-neon-low", "Gemini 4 Neon (Low)", "agy models"),
            ModelOption("gemini-4-neon-medium", "Gemini 4 Neon (Medium)", "agy models"),
            ModelOption("gemini-4-neon-high", "Gemini 4 Neon (High)", "agy models"),
            ModelOption("gemini-4-neon-xhigh", "Gemini 4 Neon (XHigh)", "agy models"),
            ModelOption("gemini-4-carbon-low", "Gemini 4 Carbon (Low)", "agy models"),
            ModelOption("gemini-4-carbon-high", "Gemini 4 Carbon (High)", "agy models"),
            ModelOption("gemini-4-hydrogen-medium", "Gemini 4 Hydrogen (Medium)", "agy models"),
            ModelOption("gemini-4-hydrogen-high", "Gemini 4 Hydrogen (High)", "agy models"),
            ModelOption("gemini-pro-orchestrator-neon", "Orchestrator (Neon)", "agy models"),
            ModelOption("gemini-pro-orchestrator", "Orchestrator (Carbon)", "agy models"),
            ModelOption("gemini-pro-orchestrator-argon", "Orchestrator (Argon)", "agy models"),
            ModelOption("claude-opus-5-5-high", "Claude Opus 5.5 (High)", "agy models"),
            ModelOption("claude-sonnet-5-5-medium", "Claude Sonnet 5.5 (Medium)", "agy models"),
            ModelOption("claude-sonnet-5-5-high", "Claude Sonnet 5.5 (High)", "agy models"),
        )
        val families = ModelCatalogGrouper.groupModels(live, "agy")
        val orchFamily = families.first { it.isOrchestrator }

        // Default resolution matches Agy Pro/Ultra: Planner = Neon/Carbon/Opus (no Argon since not enabled!),
        // Executor = Hydrogen/Neon/Sonnet, defaulting to Neon (High) + Hydrogen (High).
        val defaults = ModelCatalogGrouper.resolveOrchestratorRoles(families)
        assertEquals(
            listOf("gemini-4-neon", "gemini-4-carbon", "claude-opus-5-5"),
            defaults.plannerFamilies.map { it.familyKey },
        )
        assertEquals(
            listOf("gemini-4-hydrogen", "gemini-4-neon", "claude-sonnet-5-5"),
            defaults.executorFamilies.map { it.familyKey },
        )
        assertEquals("gemini-4-neon-high", defaults.activePlanner?.id)
        assertEquals("gemini-4-hydrogen-high", defaults.activeExecutor?.id)

        // Respects explicit settings.json planner + executor overrides
        val custom = ModelCatalogGrouper.resolveOrchestratorRoles(
            families = families,
            configuredPlanner = "claude-opus-5-5-high",
            configuredExecutor = "claude-sonnet-5-5-medium",
        )
        assertEquals("claude-opus-5-5-high", custom.activePlanner?.id)
        assertEquals("claude-sonnet-5-5-medium", custom.activeExecutor?.id)

        // Two-phase Orchestrator command uses base orchestrator when planner is Claude Opus
        val (opusCmd, opusLabel) = ModelCatalogGrouper.resolveOrchestratorCommand(
            orchestratorFamily = orchFamily,
            plannerOption = custom.activePlanner,
            executorOption = custom.activeExecutor,
        )
        assertEquals("/model gemini-pro-orchestrator", opusCmd)
        assertEquals("Orchestrator (Opus 5.5)", opusLabel)

        // Identical planner & executor runs single-agent directly (matching Agy 1.5.x)
        val neonHigh = families.first { it.familyKey == "gemini-4-neon" }
            .variants.first { it.effortKey == "high" }.option
        val (singleCmd, singleLabel) = ModelCatalogGrouper.resolveOrchestratorCommand(
            orchestratorFamily = orchFamily,
            plannerOption = neonHigh,
            executorOption = neonHigh,
        )
        assertEquals("/model gemini-4-neon-high", singleCmd)
        assertEquals("Gemini 4 Neon (High)", singleLabel)

        // Dynamic Orchestrator status-bar labels select the Orchestrator family & format cleanly
        assertTrue(ModelCatalogGrouper.isFamilySelected(orchFamily, "Orchestrator (Gemini 4 Neon)"))
        assertEquals(
            "Orchestrator · Opus 5.5 · High",
            ModelCatalogGrouper.formatCompactHeaderModel(
                activeModel = "gemini-pro-orchestrator",
                activeEffort = "",
                fastMode = false,
                orchestratorPlanner = "claude-opus-5-5-high",
            ),
        )
    }

    @Test
    fun filtersInternalAgyWorkerModelsAndMatchesCanonicalModelNames() {
        assertTrue(ModelCatalogGrouper.isInternalWorkerModel("gemini-flash-worker-agy"))
        assertFalse(ModelCatalogGrouper.isInternalWorkerModel("gemini-4-neon-high"))
        assertFalse(ModelCatalogGrouper.isInternalWorkerModel("gemini-pro-orchestrator-neon"))
        assertFalse(ModelCatalogGrouper.isInternalWorkerModel("claude-opus-5-5-high"))

        val neonOption = ModelOption("gemini-4-neon-high", "Gemini 4 Neon (High)", "agy models")
        val opusOption = ModelOption("claude-opus-5-5-high", "Claude Opus 5.5 (High)", "agy models")
        assertTrue(ModelCatalogGrouper.matchesActiveModel(neonOption, "Gemini 4 Neon high"))
        assertTrue(ModelCatalogGrouper.matchesActiveModel(opusOption, "Claude Opus 5.5 high"))

        val discovered = listOf(
            DiscoveredModelDto("gemini-4-neon-high", "Gemini 4 Neon (High)", "agy_cli"),
            DiscoveredModelDto("gemini-pro-orchestrator-neon", "Orchestrator (Neon)", "agy_cli"),
            DiscoveredModelDto("claude-opus-5-5-high", "Claude Opus 5.5 (High)", "agy_cli"),
        )
        val filtered = modelOptionsForAgent(
            agentKind = "agy",
            activeModel = "gemini-flash-worker-agy",
            discoveredLive = discovered,
            transcriptModels = listOf("gemini-flash-worker-agy", "old-legacy-model"),
            stringValue = { "Active" },
        )
        assertEquals(
            listOf("gemini-4-neon-high", "gemini-pro-orchestrator-neon", "claude-opus-5-5-high"),
            filtered.map { it.id },
        )

        val noDupOrch = modelOptionsForAgent(
            agentKind = "agy",
            activeModel = "Orchestrator (Gemini 4 Neon)",
            discoveredLive = discovered,
            transcriptModels = emptyList(),
            stringValue = { "Active" },
        )
        assertEquals(
            listOf("gemini-4-neon-high", "gemini-pro-orchestrator-neon", "claude-opus-5-5-high"),
            noDupOrch.map { it.id },
        )
        val grouped = ModelCatalogGrouper.groupModels(noDupOrch, "agy")
        val orchFamily = grouped.first { it.isOrchestrator }
        assertTrue(ModelCatalogGrouper.isFamilySelected(orchFamily, "Orchestrator (Gemini 4 Neon)"))
    }

    @Test
    fun cursorSummaryKeepsBaseModelAndParametersSeparate() {
        assertEquals(
            "Grok 4.7 · High · 256K · Fast",
            ModelCatalogGrouper.formatCursorModelSummary("Grok 4.7", "high", "256k", true),
        )
        assertEquals("auto", ModelCatalogGrouper.cursorCatalogGroup("default", "Auto"))
        assertEquals("grok", ModelCatalogGrouper.cursorCatalogGroup("grok-4.7", "Grok 4.7"))
        assertEquals("composer", ModelCatalogGrouper.cursorCatalogGroup("composer-2.5", "Composer 2.5"))
    }

    @Test
    fun resolvesAgyAcpSpacedModelIdsForOrchestratorRolesAndEfforts() {
        val acpChoices = listOf(
            ModelOption("Gemini Neon (Low)", "Gemini Neon (Low)", "", "Gemini Neon (Low)"),
            ModelOption("Gemini Neon (Medium)", "Gemini Neon (Medium)", "", "Gemini Neon (Medium)"),
            ModelOption("Gemini Neon (High)", "Gemini Neon (High)", "", "Gemini Neon (High)"),
            ModelOption("Gemini Neon (XHigh)", "Gemini Neon (XHigh)", "", "Gemini Neon (XHigh)"),
            ModelOption("Gemini Carbon (Medium)", "Gemini Carbon (Medium)", "", "Gemini Carbon (Medium)"),
            ModelOption("Gemini Carbon (High)", "Gemini Carbon (High)", "", "Gemini Carbon (High)"),
            ModelOption("Gemini Helium (High)", "Gemini Helium (High)", "", "Gemini Helium (High)"),
            ModelOption("Gemini Hydrogen (Medium)", "Gemini Hydrogen (Medium)", "", "Gemini Hydrogen (Medium)"),
            ModelOption("Gemini Hydrogen (High)", "Gemini Hydrogen (High)", "", "Gemini Hydrogen (High)"),
            ModelOption("Orchestrator (Neon)", "Orchestrator (Neon)", "", "Orchestrator (Neon)"),
            ModelOption("Orchestrator (Carbon)", "Orchestrator (Carbon)", "", "Orchestrator (Carbon)"),
        )
        val families = ModelCatalogGrouper.groupModels(acpChoices, "agy")
        val orchFamily = families.first { it.isOrchestrator }

        val resolved = ModelCatalogGrouper.resolveOrchestratorRoles(
            families = families,
            configuredPlanner = "gemini-4-neon-xhigh",
            configuredExecutor = "gemini-4-hydrogen-medium",
        )
        assertEquals(listOf("gemini-neon", "gemini-carbon"), resolved.plannerFamilies.map { it.familyKey })
        assertEquals(listOf("gemini-hydrogen", "gemini-neon", "gemini-helium"), resolved.executorFamilies.map { it.familyKey })
        assertEquals("Gemini Neon (XHigh)", resolved.activePlanner?.id)
        assertEquals("Gemini Hydrogen (Medium)", resolved.activeExecutor?.id)

        val (cmd, label) = ModelCatalogGrouper.resolveOrchestratorCommand(
            orchestratorFamily = orchFamily,
            plannerOption = resolved.activePlanner,
            executorOption = resolved.activeExecutor,
        )
        assertEquals("/model Orchestrator (Neon)", cmd)
        assertEquals("Orchestrator (Neon)", label)
        assertEquals(
            "Orchestrator · Neon · xHigh",
            ModelCatalogGrouper.formatCompactHeaderModel(
                activeModel = "Orchestrator (Neon)",
                activeEffort = "",
                fastMode = false,
                orchestratorPlanner = "Gemini Neon (XHigh)",
            ),
        )
    }

    @Test
    fun synthesizesOrchestratorRoleEffortsFromSeparateThoughtLevelOptionAndExtraLabels() {
        assertTrue(ModelCatalogGrouper.agyVersionSupportsOrchestratorRoles("1.5.14"))
        assertTrue(ModelCatalogGrouper.agyVersionSupportsOrchestratorRoles("v1.6.0"))
        assertFalse(ModelCatalogGrouper.agyVersionSupportsOrchestratorRoles("1.5.13"))
        assertFalse(ModelCatalogGrouper.agyVersionSupportsOrchestratorRoles(""))
        assertTrue(ModelCatalogGrouper.isAgyAgent("agy"))
        assertTrue(ModelCatalogGrouper.isAgyAgent("acp:antigravity-acp"))
        assertFalse(ModelCatalogGrouper.isAgyAgent("codex"))

        // Extra / Extra High / None / Minimal grouping
        val extraGrouped = ModelCatalogGrouper.groupModels(
            listOf(
                ModelOption("Gemini Neon (None)", "Gemini Neon (None)", "", "Gemini Neon (None)"),
                ModelOption("Gemini Neon (Minimal)", "Gemini Neon (Minimal)", "", "Gemini Neon (Minimal)"),
                ModelOption("Gemini Neon (Extra High)", "Gemini Neon (Extra High)", "", "Gemini Neon (Extra High)"),
            ),
            "agy",
        )
        assertEquals(1, extraGrouped.size)
        assertEquals(listOf("none", "low", "xhigh"), extraGrouped[0].variants.map { it.effortKey })

        // Base models without effort suffixes gain variants from ACP thought_level choices
        val baseChoices = listOf(
            ModelOption("gemini-4-neon", "Gemini 4 Neon", "", "gemini-4-neon"),
            ModelOption("gemini-4-hydrogen", "Gemini 4 Hydrogen", "", "gemini-4-hydrogen"),
            ModelOption("gemini-pro-orchestrator-neon", "Orchestrator (Neon)", "", "gemini-pro-orchestrator-neon"),
        )
        val families = ModelCatalogGrouper.groupModels(baseChoices, "acp:antigravity-acp")
        val resolved = ModelCatalogGrouper.resolveOrchestratorRoles(
            families = families,
            configuredPlanner = "gemini-4-neon-xhigh",
            configuredExecutor = "gemini-4-hydrogen-medium",
            effortChoices = listOf(
                "low" to "Low",
                "medium" to "Medium",
                "high" to "High",
                "extra" to "Extra",
            ),
        )
        val plannerFam = resolved.plannerFamilies.first()
        val execFam = resolved.executorFamilies.first()
        assertTrue(plannerFam.hasEffortVariants)
        assertTrue(execFam.hasEffortVariants)
        assertEquals(listOf("low", "medium", "high", "xhigh"), plannerFam.variants.map { it.effortKey })
        assertEquals("gemini-4-neon-xhigh", resolved.activePlanner?.id)
        assertEquals("gemini-4-neon", resolved.activePlanner?.commandValue)
        assertEquals("extra", resolved.activePlanner?.hint)
        assertEquals("gemini-4-hydrogen-medium", resolved.activeExecutor?.id)
        assertEquals("gemini-4-hydrogen", resolved.activeExecutor?.commandValue)
        assertEquals("medium", resolved.activeExecutor?.hint)
    }
}

package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.ui.components.ModelOption

data class EffortVariant(
    val effortKey: String,
    val effortLabel: String,
    val option: ModelOption,
)

data class GroupedModelFamily(
    val familyKey: String,
    val displayName: String,
    val brandKey: String,
    val variants: List<EffortVariant>,
    val standaloneOption: ModelOption?,
    val isFastModel: Boolean,
    val isOrchestrator: Boolean = false,
    val subtitle: String = "",
) {
    val hasEffortVariants: Boolean get() = variants.size > 1
}

data class OrchestratorRoleCandidates(
    val plannerFamilies: List<GroupedModelFamily>,
    val executorFamilies: List<GroupedModelFamily>,
    val activePlanner: ModelOption?,
    val activeExecutor: ModelOption?,
)

object ModelCatalogGrouper {
    private val EFFORT_ORDER = listOf("none", "low", "medium", "high", "xhigh", "max")
    private val ORCHESTRATOR_ORDER = listOf("neon", "carbon", "argon")
    private val ID_EFFORT_SUFFIX_RE = Regex(
        """^(.+?)-(none|minimal|min|low|medium|med|high|xhigh|extra[-_ ]?high|extra|max)$""",
        RegexOption.IGNORE_CASE,
    )
    private val LABEL_EFFORT_PAREN_RE = Regex(
        """^(.+?)\s*\((none|minimal|min|low|medium|med|high|xhigh|extra[-_ ]?high|extra|max)\)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val SEMVER_RE = Regex("""\bv?(\d+)\.(\d+)(?:\.(\d+))?(?:-[A-Za-z0-9.-]+)?\b""")
    private val ORCHESTRATOR_LABEL_RE = Regex("""^orchestrator\s*\(([^)]+)\)\s*$""", RegexOption.IGNORE_CASE)
    private val ORCHESTRATOR_ID_RE = Regex("""^.*orchestrator(?:-([a-z0-9]+))?$""", RegexOption.IGNORE_CASE)
    // Match only explicit Fast model variants (never flash/mini/haiku/lite/spark/turbo).
    private val FAST_TOKEN_RE = Regex("""(?:^|[\s\-_./(])fast(?:$|[\s\-_./)])""", RegexOption.IGNORE_CASE)

    fun isAgyAgent(agentKind: String): Boolean {
        val trimmed = agentKind.trim()
        return AgentHarness.fromAgentKind(trimmed) == AgentHarness.AGY ||
            trimmed.equals("acp:antigravity-acp", ignoreCase = true)
    }

    fun agyVersionSupportsOrchestratorRoles(version: String): Boolean {
        val match = SEMVER_RE.find(version.trim()) ?: return false
        val major = match.groupValues[1].toIntOrNull() ?: return false
        val minor = match.groupValues[2].toIntOrNull() ?: return false
        val patch = match.groupValues[3].toIntOrNull() ?: 0
        return when {
            major != 1 -> major > 1
            minor != 5 -> minor > 5
            else -> patch >= 14
        }
    }

    private fun agySettingsEffortSuffix(effortKey: String): String = when (effortKey.trim().lowercase()) {
        "none" -> "None"
        "low", "minimal", "min" -> "Low"
        "medium", "med" -> "Medium"
        "high" -> "High"
        "xhigh", "extra", "extra high", "extra_high", "extra-high" -> "XHigh"
        "max" -> "Max"
        else -> effortKey.replaceFirstChar { it.uppercase() }
    }

    fun effortDisplayLabel(effortKey: String): String = when (effortKey.trim().lowercase()) {
        "none" -> "None"
        "low", "minimal", "min" -> "Low"
        "medium", "med" -> "Med"
        "high" -> "High"
        "xhigh", "extra", "extra high", "extra_high", "extra-high" -> "xHigh"
        "max" -> "Max"
        else -> effortKey.replaceFirstChar { it.uppercase() }
    }

    fun extractEffortFromModel(modelIdOrLabel: String): String? {
        val trimmed = modelIdOrLabel.trim()
        if (trimmed.isEmpty()) return null
        if (isOrchestratorModel(trimmed, trimmed)) return null
        ID_EFFORT_SUFFIX_RE.matchEntire(trimmed)?.let { m ->
            return normalizeEffortKey(m.groupValues[2])
        }
        LABEL_EFFORT_PAREN_RE.matchEntire(trimmed)?.let { m ->
            return normalizeEffortKey(m.groupValues[2])
        }
        return null
    }

    fun isOrchestratorModel(id: String, label: String): Boolean {
        val lowerId = id.trim().lowercase()
        val lowerLabel = label.trim().lowercase()
        return lowerId.contains("orchestrator") || lowerLabel.startsWith("orchestrator")
    }

    fun extractOrchestratorTier(id: String, label: String): Pair<String, String>? {
        if (!isOrchestratorModel(id, label)) return null
        ORCHESTRATOR_LABEL_RE.matchEntire(label.trim())?.let { m ->
            val raw = m.groupValues[1].trim()
            if (raw.isNotEmpty()) {
                return raw.lowercase() to raw.replaceFirstChar { it.uppercase() }
            }
        }
        ORCHESTRATOR_ID_RE.matchEntire(id.trim())?.let { m ->
            val suffix = m.groupValues[1].trim().lowercase()
            return if (suffix.isEmpty()) {
                "carbon" to "Carbon"
            } else {
                suffix to suffix.replaceFirstChar { it.uppercase() }
            }
        }
        return "default" to "Default"
    }

    fun isFastStyleModel(id: String, label: String): Boolean {
        return FAST_TOKEN_RE.containsMatchIn(id) || FAST_TOKEN_RE.containsMatchIn(label)
    }

    fun resolveBrandKey(id: String, label: String, fallbackAgent: String): String {
        val probe = "$id $label".lowercase()
        return when {
            probe.contains("gemini") || probe.contains("orchestrator") -> "gemini"
            probe.contains("claude") || probe.contains("sonnet") || probe.contains("opus") || probe.contains("haiku") -> "claude"
            probe.contains("gpt") || probe.contains("codex") || probe.contains("o1") || probe.contains("o3") || probe.contains("o4") -> "codex"
            probe.contains("cursor") || probe.contains("composer") || probe.contains("grok") -> "cursor"
            probe.contains("deepseek") -> "deepseek"
            else -> fallbackAgent
        }
    }

    fun groupModels(options: List<ModelOption>, fallbackAgent: String): List<GroupedModelFamily> {
        if (options.isEmpty()) return emptyList()

        data class MutableFamily(
            val familyKey: String,
            var displayName: String,
            val brandKey: String,
            val variantsByKey: LinkedHashMap<String, EffortVariant> = LinkedHashMap(),
            var standalone: ModelOption? = null,
            var isFast: Boolean = false,
            var isOrchestrator: Boolean = false,
            var subtitle: String = "",
        )

        val families = LinkedHashMap<String, MutableFamily>()
        // Codex uses separate session options. A suffix like "-high" can be part of a real ID.
        val harness = AgentHarness.fromAgentKind(fallbackAgent)
        val isCodex = harness == AgentHarness.CODEX
        val isCursor = harness == AgentHarness.CURSOR

        for (opt in options) {
            val orchTier = if (isCodex) null else extractOrchestratorTier(opt.id, opt.label)
            if (orchTier != null) {
                val (tierKey, tierLabel) = orchTier
                val fam = families.getOrPut("gemini-pro-orchestrator") {
                    MutableFamily(
                        familyKey = "gemini-pro-orchestrator",
                        displayName = "Orchestrator",
                        brandKey = "gemini",
                        isFast = false,
                        isOrchestrator = true,
                        subtitle = "Planner + Executor 双模型调度",
                    )
                }
                if (!fam.variantsByKey.containsKey(tierKey)) {
                    fam.variantsByKey[tierKey] = EffortVariant(
                        effortKey = tierKey,
                        effortLabel = tierLabel,
                        option = opt,
                    )
                }
                continue
            }

            // Cursor ids are account catalog entries (`grok-4.6`, `composer-2.5-fast`), not Agy effort aliases.
            val idMatch = if (isCodex || isCursor) null else ID_EFFORT_SUFFIX_RE.matchEntire(opt.id.trim())
            val labelMatch = if (isCodex || isCursor) null else LABEL_EFFORT_PAREN_RE.matchEntire(opt.label.trim())

            val effortKey = idMatch?.groupValues?.get(2)?.let(::normalizeEffortKey)
                ?: labelMatch?.groupValues?.get(2)?.let(::normalizeEffortKey)

            if (effortKey != null) {
                val rawBase = idMatch?.groupValues?.get(1)?.trim()
                    ?: labelMatch?.groupValues?.get(1)?.trim()
                    ?: opt.id.trim()
                val baseId = rawBase.lowercase().replace(Regex("""[\s_]+"""), "-")
                val baseLabel = labelMatch?.groupValues?.get(1)?.trim()?.ifBlank { null }
                    ?: prettifyFamilyId(baseId)
                val fam = families.getOrPut(baseId) {
                    MutableFamily(
                        familyKey = baseId,
                        displayName = baseLabel,
                        brandKey = resolveBrandKey(opt.id, opt.label, fallbackAgent),
                        isFast = isCursor && isFastStyleModel(opt.id, opt.label),
                    )
                }
                if (fam.displayName == fam.familyKey && baseLabel != baseId) {
                    fam.displayName = baseLabel
                }
                if (!fam.variantsByKey.containsKey(effortKey)) {
                    fam.variantsByKey[effortKey] = EffortVariant(
                        effortKey = effortKey,
                        effortLabel = effortDisplayLabel(effortKey),
                        option = opt,
                    )
                }
            } else {
                val key = "single:${opt.id.trim().lowercase()}"
                if (!families.containsKey(key)) {
                    families[key] = MutableFamily(
                        familyKey = key,
                        displayName = opt.label.ifBlank { opt.id },
                        brandKey = resolveBrandKey(opt.id, opt.label, fallbackAgent),
                        standalone = opt,
                        isFast = isCursor && isFastStyleModel(opt.id, opt.label),
                    )
                }
            }
        }

        return families.values.map { fam ->
            val orderList = if (fam.isOrchestrator) ORCHESTRATOR_ORDER else EFFORT_ORDER
            val sortedVariants = fam.variantsByKey.values.sortedBy { variant ->
                val pos = orderList.indexOf(variant.effortKey)
                if (pos >= 0) pos else 99
            }
            GroupedModelFamily(
                familyKey = fam.familyKey,
                displayName = fam.displayName,
                brandKey = fam.brandKey,
                variants = sortedVariants,
                standaloneOption = fam.standalone ?: sortedVariants.singleOrNull()?.option,
                isFastModel = fam.isFast,
                isOrchestrator = fam.isOrchestrator,
                subtitle = fam.subtitle,
            )
        }
    }

    private val MULTI_DASH_RE = Regex("-{2,}")
    private val GEMINI_GEN_PREFIX_RE = Regex("""^gemini-\d+-""")

    private fun canonicalModelKeyLoose(raw: String): String =
        GEMINI_GEN_PREFIX_RE.replaceFirst(canonicalModelKey(raw), "gemini-")

    private fun matchesConfiguredRole(option: ModelOption, target: String): Boolean {
        if (matchesActiveModel(option, target)) return true
        val looseTarget = canonicalModelKeyLoose(target)
        if (looseTarget.isEmpty()) return false
        return looseTarget == canonicalModelKeyLoose(option.id) ||
            looseTarget == canonicalModelKeyLoose(option.commandValue) ||
            looseTarget == canonicalModelKeyLoose(option.label)
    }

    fun isInternalWorkerModel(modelIdOrLabel: String): Boolean {
        val lower = modelIdOrLabel.trim().lowercase()
        if (lower.isEmpty()) return false
        return lower.contains("-worker") || lower.contains("_worker") || lower.endsWith("worker")
    }

    fun canonicalModelKey(raw: String): String {
        val normalized = raw.trim()
            .lowercase()
            .replace('(', ' ')
            .replace(')', ' ')
            .replace(Regex("""[\s_]+"""), "-")
        return MULTI_DASH_RE.replace(normalized, "-").trim('-')
    }

    fun matchesActiveModel(option: ModelOption, activeModel: String): Boolean {
        if (activeModel.isBlank()) return false
        if (activeModel.equals(option.id, ignoreCase = true) ||
            activeModel.equals(option.commandValue, ignoreCase = true) ||
            activeModel.equals(option.label, ignoreCase = true)
        ) {
            return true
        }
        val targetKey = canonicalModelKey(activeModel)
        if (targetKey.isEmpty()) return false
        return targetKey == canonicalModelKey(option.id) ||
            targetKey == canonicalModelKey(option.commandValue) ||
            targetKey == canonicalModelKey(option.label)
    }

    fun findActiveVariant(family: GroupedModelFamily, activeModel: String): EffortVariant? {
        if (activeModel.isBlank()) return null
        return family.variants.firstOrNull { matchesActiveModel(it.option, activeModel) }
    }

    fun isFamilySelected(family: GroupedModelFamily, activeModel: String): Boolean {
        if (activeModel.isBlank()) return false
        if (family.isOrchestrator && isOrchestratorModel(activeModel, activeModel)) return true
        if (family.variants.any { matchesActiveModel(it.option, activeModel) }) return true
        return family.standaloneOption?.let { matchesActiveModel(it, activeModel) } == true
    }

    fun pickBestVariant(family: GroupedModelFamily, preferredEffort: String): ModelOption? {
        if (family.variants.isEmpty()) return family.standaloneOption
        if (family.isOrchestrator) {
            return family.variants.firstOrNull { it.effortKey == "neon" }?.option
                ?: family.variants.first().option
        }
        val norm = normalizeEffortKey(preferredEffort)
        if (norm.isNotEmpty()) {
            family.variants.firstOrNull { it.effortKey == norm }?.let { return it.option }
        }
        for (fallback in listOf("high", "medium", "low", "xhigh", "max")) {
            family.variants.firstOrNull { it.effortKey == fallback }?.let { return it.option }
        }
        return family.variants.first().option
    }

    /**
     * Agy 1.5.x Orchestrator defaults each role to `high` when offered, falling back to the
     * family's highest offered reasoning level otherwise.
     */
    fun pickOrchestratorRoleDefaultVariant(family: GroupedModelFamily): ModelOption? {
        if (family.variants.isEmpty()) return family.standaloneOption
        for (preferred in listOf("high", "xhigh", "max", "medium", "low")) {
            family.variants.firstOrNull { it.effortKey == preferred }?.let { return it.option }
        }
        return family.variants.last().option
    }

    /**
     * Dynamically derives Agy Orchestrator Planner & Executor candidate families strictly from
     * the account's live non-orchestrator models returned by `agy models`.
     */
    fun resolveOrchestratorRoles(
        families: List<GroupedModelFamily>,
        configuredPlanner: String = "",
        configuredExecutor: String = "",
        effortChoices: List<Pair<String, String>> = emptyList(),
    ): OrchestratorRoleCandidates {
        val normalizedEfforts = LinkedHashMap<String, String>()
        for ((rawValue, rawName) in effortChoices) {
            val key = normalizeEffortKey(rawValue).ifEmpty { normalizeEffortKey(rawName) }
            if (key.isNotEmpty() && !normalizedEfforts.containsKey(key)) {
                normalizedEfforts[key] = rawValue
            }
        }
        val sortedEfforts = normalizedEfforts.entries.sortedBy { (key, _) ->
            val pos = EFFORT_ORDER.indexOf(key)
            if (pos >= 0) pos else 99
        }

        fun enrichWithEffortChoices(fam: GroupedModelFamily): GroupedModelFamily {
            if (fam.variants.size > 1 || sortedEfforts.size < 2) return fam
            val baseOption = fam.standaloneOption ?: fam.variants.singleOrNull()?.option ?: return fam
            val cleanBaseId = LABEL_EFFORT_PAREN_RE.matchEntire(baseOption.id.trim())?.groupValues?.get(1)?.trim()
                ?: ID_EFFORT_SUFFIX_RE.matchEntire(baseOption.id.trim())?.groupValues?.get(1)?.trim()
                ?: baseOption.id.trim()
            val cleanBaseLabel = LABEL_EFFORT_PAREN_RE.matchEntire(baseOption.label.trim())?.groupValues?.get(1)?.trim()
                ?: ID_EFFORT_SUFFIX_RE.matchEntire(baseOption.label.trim())?.groupValues?.get(1)?.trim()
                ?: baseOption.label.ifBlank { cleanBaseId }
            val synthVariants = sortedEfforts.map { (effortKey, rawChoiceValue) ->
                val suffix = agySettingsEffortSuffix(effortKey)
                val synthId = if (cleanBaseId.contains(' ')) "$cleanBaseId ($suffix)" else "$cleanBaseId-$effortKey"
                val synthLabel = "$cleanBaseLabel ($suffix)"
                EffortVariant(
                    effortKey = effortKey,
                    effortLabel = effortDisplayLabel(effortKey),
                    option = ModelOption(
                        id = synthId,
                        label = synthLabel,
                        hint = rawChoiceValue,
                        commandValue = baseOption.commandValue,
                    ),
                )
            }
            return fam.copy(variants = synthVariants, standaloneOption = null)
        }

        val standalone = families.filter { !it.isOrchestrator }.map(::enrichWithEffortChoices)
        if (standalone.isEmpty()) {
            return OrchestratorRoleCandidates(emptyList(), emptyList(), null, null)
        }

        fun isConfiguredFamily(fam: GroupedModelFamily, target: String): Boolean {
            if (target.isBlank()) return false
            if (isFamilySelected(fam, target)) return true
            if (fam.variants.any { matchesConfiguredRole(it.option, target) }) return true
            if (fam.standaloneOption?.let { matchesConfiguredRole(it, target) } == true) return true
            val looseTarget = canonicalModelKeyLoose(target)
            return looseTarget.isNotEmpty() && (
                looseTarget == canonicalModelKeyLoose(fam.familyKey) ||
                    looseTarget == canonicalModelKeyLoose(fam.displayName)
                )
        }

        fun plannerRank(fam: GroupedModelFamily): Int {
            val k = fam.familyKey.lowercase()
            return when {
                k.contains("gemini") && k.contains("neon") -> 0
                k.contains("gemini") && k.contains("carbon") -> 1
                k.contains("claude") && k.contains("opus") -> 2
                k.contains("gemini") && k.contains("argon") -> 3
                isConfiguredFamily(fam, configuredPlanner) -> 4
                else -> -1
            }
        }

        fun executorRank(fam: GroupedModelFamily): Int {
            val k = fam.familyKey.lowercase()
            return when {
                k.contains("gemini") && k.contains("hydrogen") -> 0
                k.contains("gemini") && k.contains("neon") -> 1
                k.contains("claude") && k.contains("sonnet") -> 2
                k.contains("gemini") && k.contains("helium") -> 3
                isConfiguredFamily(fam, configuredExecutor) -> 4
                else -> -1
            }
        }

        val plannerFamilies = standalone
            .mapNotNull { fam -> plannerRank(fam).takeIf { it >= 0 }?.let { it to fam } }
            .sortedBy { it.first }
            .map { it.second }
            .ifEmpty { standalone }

        val executorFamilies = standalone
            .mapNotNull { fam -> executorRank(fam).takeIf { it >= 0 }?.let { it to fam } }
            .sortedBy { it.first }
            .map { it.second }
            .ifEmpty { standalone }

        fun findMatchingOption(pool: List<GroupedModelFamily>, target: String): ModelOption? {
            if (target.isBlank()) return null
            for (fam in pool) {
                fam.variants.firstOrNull { matchesActiveModel(it.option, target) }?.let { return it.option }
                fam.standaloneOption?.takeIf { matchesActiveModel(it, target) }?.let { return it }
            }
            for (fam in pool) {
                fam.variants.firstOrNull { matchesConfiguredRole(it.option, target) }?.let { return it.option }
                fam.standaloneOption?.takeIf { matchesConfiguredRole(it, target) }?.let { return it }
            }
            val looseTarget = canonicalModelKeyLoose(target)
            for (fam in pool) {
                if (fam.familyKey.equals(target.trim(), ignoreCase = true) ||
                    fam.displayName.equals(target.trim(), ignoreCase = true) ||
                    (looseTarget.isNotEmpty() && (
                        looseTarget == canonicalModelKeyLoose(fam.familyKey) ||
                            looseTarget == canonicalModelKeyLoose(fam.displayName)
                        ))
                ) {
                    return pickOrchestratorRoleDefaultVariant(fam)
                }
            }
            return null
        }

        val activePlanner = findMatchingOption(plannerFamilies, configuredPlanner)
            ?: findMatchingOption(standalone, configuredPlanner)
            ?: plannerFamilies.firstOrNull()?.let(::pickOrchestratorRoleDefaultVariant)

        val activeExecutor = findMatchingOption(executorFamilies, configuredExecutor)
            ?: findMatchingOption(standalone, configuredExecutor)
            ?: executorFamilies.firstOrNull()?.let(::pickOrchestratorRoleDefaultVariant)

        return OrchestratorRoleCandidates(
            plannerFamilies = plannerFamilies,
            executorFamilies = executorFamilies,
            activePlanner = activePlanner,
            activeExecutor = activeExecutor,
        )
    }

    /**
     * Resolves the `/model` slash command and display label for an Orchestrator Planner + Executor pair.
     * Matches Agy 1.5.x behavior: identical planner & executor runs directly as a single model.
     */
    fun resolveOrchestratorCommand(
        orchestratorFamily: GroupedModelFamily?,
        plannerOption: ModelOption?,
        executorOption: ModelOption?,
    ): Pair<String, String> {
        if (plannerOption != null &&
            executorOption != null &&
            plannerOption.id.equals(executorOption.id, ignoreCase = true)
        ) {
            return "/model ${plannerOption.commandValue}" to plannerOption.label
        }
        val plannerLower = plannerOption?.id?.lowercase().orEmpty()
        val variants = orchestratorFamily?.variants.orEmpty()
        val preferredAlias = when {
            plannerLower.contains("neon") -> variants.firstOrNull { it.effortKey == "neon" }?.option
            plannerLower.contains("carbon") -> variants.firstOrNull { it.effortKey == "carbon" }?.option
            plannerLower.contains("argon") -> variants.firstOrNull { it.effortKey == "argon" }?.option
            else -> null
        } ?: variants.firstOrNull { it.option.id.equals("gemini-pro-orchestrator", ignoreCase = true) }?.option
            ?: variants.firstOrNull()?.option
            ?: orchestratorFamily?.standaloneOption

        val cmdValue = preferredAlias?.commandValue?.ifBlank { null } ?: "gemini-pro-orchestrator"
        val shortPlanner = plannerOption?.let { compactOrchestratorRoleLabel(it.label.ifBlank { it.id }) }.orEmpty()
        val displayLabel = if (shortPlanner.isNotBlank()) "Orchestrator ($shortPlanner)" else "Orchestrator"
        return "/model $cmdValue" to displayLabel
    }

    fun compactOrchestratorRoleLabel(modelIdOrLabel: String): String {
        val trimmed = modelIdOrLabel.trim()
        if (trimmed.isEmpty()) return ""
        val cleanBase = LABEL_EFFORT_PAREN_RE.matchEntire(trimmed)?.groupValues?.get(1)?.trim()
            ?: ID_EFFORT_SUFFIX_RE.matchEntire(trimmed)?.groupValues?.get(1)?.let(::prettifyFamilyId)
            ?: trimmed
        return cleanBase
            .removePrefix("Gemini 4 ")
            .removePrefix("Gemini ")
            .removePrefix("Claude ")
            .trim()
            .ifBlank { cleanBase }
    }

    /**
     * Produces a compact top-bar display string such as `Gemini 4 Neon · High`,
     * `Orchestrator · Neon`, `Orchestrator · Opus 5.5`, or `gpt-6.2-sol · xHigh · Fast`.
     */
    fun formatCursorModelSummary(
        label: String,
        effort: String,
        contextSize: String,
        fast: Boolean,
    ): String {
        val name = label.trim().ifBlank { "选择模型" }
        return buildString {
            append(name)
            if (effort.isNotBlank()) {
                append(" · ")
                append(effortDisplayLabel(effort))
            }
            if (contextSize.isNotBlank()) {
                append(" · ")
                append(contextSize.trim().uppercase())
            }
            if (fast) append(" · Fast")
        }
    }

    fun cursorCatalogGroup(id: String, label: String): String {
        val probe = "$id $label".lowercase()
        return when {
            id.equals("default", true) || id.equals("auto", true) || label.equals("Auto", true) -> "auto"
            probe.contains("composer") -> "composer"
            probe.contains("grok") -> "grok"
            probe.contains("claude") || probe.contains("sonnet") || probe.contains("opus") || probe.contains("haiku") -> "claude"
            probe.contains("gpt") || probe.contains("codex") -> "gpt"
            probe.contains("gemini") -> "gemini"
            else -> "other"
        }
    }

    fun formatCompactHeaderModel(
        activeModel: String,
        activeEffort: String,
        fastMode: Boolean,
        orchestratorPlanner: String = "",
    ): String {
        val base = activeModel.trim()
        if (base.isEmpty()) return "选择模型"

        val orchTier = extractOrchestratorTier(base, base)
        if (orchTier != null) {
            val plannerShort = compactOrchestratorRoleLabel(orchestratorPlanner)
            if (plannerShort.isNotBlank()) {
                val plannerEffort = extractEffortFromModel(orchestratorPlanner)
                return if (!plannerEffort.isNullOrBlank()) {
                    "Orchestrator · $plannerShort · ${effortDisplayLabel(plannerEffort)}"
                } else {
                    "Orchestrator · $plannerShort"
                }
            }
            val tierShort = compactOrchestratorRoleLabel(orchTier.second).ifBlank { orchTier.second }
            return "Orchestrator · $tierShort"
        }

        val embeddedEffort = extractEffortFromModel(base)
        val cleanBase = LABEL_EFFORT_PAREN_RE.matchEntire(base)?.groupValues?.get(1)?.trim()
            ?: ID_EFFORT_SUFFIX_RE.matchEntire(base)?.groupValues?.get(1)?.let(::prettifyFamilyId)
            ?: base

        val shownEffort = normalizeEffortKey(activeEffort).ifEmpty { embeddedEffort.orEmpty() }
        return buildString {
            append(cleanBase)
            if (shownEffort.isNotEmpty()) {
                append(" · ")
                append(effortDisplayLabel(shownEffort))
            }
            if (fastMode) {
                append(" · Fast")
            }
        }
    }

    private fun normalizeEffortKey(raw: String): String = when (raw.trim().lowercase()) {
        "none" -> "none"
        "low", "minimal", "min" -> "low"
        "medium", "med" -> "medium"
        "high" -> "high"
        "xhigh", "extra", "extra high", "extra_high", "extra-high" -> "xhigh"
        "max" -> "max"
        else -> ""
    }

    private fun prettifyFamilyId(rawId: String): String {
        val tokens = rawId.split('-').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return rawId
        val out = StringBuilder()
        for (i in tokens.indices) {
            val token = tokens[i]
            val formatted = if (token.all { it.isDigit() || it == '.' }) {
                token
            } else {
                token.replaceFirstChar { it.uppercase() }
            }
            if (i > 0) {
                val prevIsDigits = tokens[i - 1].all { it.isDigit() }
                val currIsDigits = token.all { it.isDigit() }
                out.append(if (prevIsDigits && currIsDigits) '.' else ' ')
            }
            out.append(formatted)
        }
        return out.toString()
    }
}

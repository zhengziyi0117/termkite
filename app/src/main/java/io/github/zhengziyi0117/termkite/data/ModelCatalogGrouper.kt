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

object ModelCatalogGrouper {
    private val EFFORT_ORDER = listOf("low", "medium", "high", "xhigh", "max")
    private val ORCHESTRATOR_ORDER = listOf("neon", "carbon", "argon")
    private val ID_EFFORT_SUFFIX_RE = Regex("""^(.+?)-(low|medium|high|xhigh|max)$""", RegexOption.IGNORE_CASE)
    private val LABEL_EFFORT_PAREN_RE = Regex("""^(.+?)\s*\((low|medium|med|high|xhigh|max)\)\s*$""", RegexOption.IGNORE_CASE)
    private val ORCHESTRATOR_LABEL_RE = Regex("""^orchestrator\s*\(([^)]+)\)\s*$""", RegexOption.IGNORE_CASE)
    private val ORCHESTRATOR_ID_RE = Regex("""^.*orchestrator(?:-([a-z0-9]+))?$""", RegexOption.IGNORE_CASE)
    // Strict token boundary matching so "gemini" NEVER matches "mini".
    private val FAST_TOKEN_RE = Regex("""(?:^|[\s\-_./(])(fast|flash|mini|haiku|lite|spark|turbo)(?:$|[\s\-_./)])""", RegexOption.IGNORE_CASE)

    fun effortDisplayLabel(effortKey: String): String = when (effortKey.trim().lowercase()) {
        "low" -> "Low"
        "medium", "med" -> "Med"
        "high" -> "High"
        "xhigh" -> "xHigh"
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

        for (opt in options) {
            val orchTier = extractOrchestratorTier(opt.id, opt.label)
            if (orchTier != null) {
                val (tierKey, tierLabel) = orchTier
                val fam = families.getOrPut("gemini-pro-orchestrator") {
                    MutableFamily(
                        familyKey = "gemini-pro-orchestrator",
                        displayName = "Orchestrator",
                        brandKey = "gemini",
                        isFast = false,
                        isOrchestrator = true,
                        subtitle = "智能调度 · 选择具体子模型",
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

            val idMatch = ID_EFFORT_SUFFIX_RE.matchEntire(opt.id.trim())
            val labelMatch = LABEL_EFFORT_PAREN_RE.matchEntire(opt.label.trim())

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
                        isFast = isFastStyleModel(opt.id, opt.label),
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
                        isFast = isFastStyleModel(opt.id, opt.label),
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

    fun matchesActiveModel(option: ModelOption, activeModel: String): Boolean {
        if (activeModel.isBlank()) return false
        return activeModel.equals(option.id, ignoreCase = true) ||
            activeModel.equals(option.commandValue, ignoreCase = true) ||
            activeModel.equals(option.label, ignoreCase = true)
    }

    fun findActiveVariant(family: GroupedModelFamily, activeModel: String): EffortVariant? {
        if (activeModel.isBlank()) return null
        return family.variants.firstOrNull { matchesActiveModel(it.option, activeModel) }
    }

    fun isFamilySelected(family: GroupedModelFamily, activeModel: String): Boolean {
        if (activeModel.isBlank()) return false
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
     * Produces a compact top-bar display string such as `Gemini 4 Neon · High`,
     * `Orchestrator · Neon`, or `gpt-6.2-sol · xHigh · Fast`.
     */
    fun formatCompactHeaderModel(
        activeModel: String,
        activeEffort: String,
        fastMode: Boolean,
    ): String {
        val base = activeModel.trim()
        if (base.isEmpty()) return "选择模型"

        val orchTier = extractOrchestratorTier(base, base)
        if (orchTier != null) {
            return "Orchestrator · ${orchTier.second}"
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
        "low", "minimal" -> "low"
        "medium", "med" -> "medium"
        "high" -> "high"
        "xhigh", "extra_high", "extra-high" -> "xhigh"
        "max" -> "max"
        else -> ""
    }

    private fun prettifyFamilyId(rawId: String): String {
        return rawId.split('-')
            .filter { it.isNotBlank() }
            .joinToString(" ") { token ->
                if (token.all { it.isDigit() || it == '.' }) token
                else token.replaceFirstChar { it.uppercase() }
            }
    }
}

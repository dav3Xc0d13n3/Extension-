package com.example.tools

data class RiskEvaluation(
    val requiresConfirmation: Boolean,
    val riskLevel: ToolRiskLevel,
    val matchedKeyword: String? = null,
    val actionKey: String,
    val confirmationPrompt: String = "",
    val actionSummary: String = ""
)

object RiskPolicy {
    private val HIGH_RISK_KEYWORDS = listOf(
        "send",
        "submit",
        "delete",
        "remove",
        "erase",
        "buy",
        "purchase",
        "pay",
        "checkout",
        "place order",
        "confirm order",
        "transfer"
    )

    private val WORD_REGEX_MAP = HIGH_RISK_KEYWORDS.associateWith { kw ->
        Regex("\\b${Regex.escape(kw)}\\b", RegexOption.IGNORE_CASE)
    }

    fun detectHighRiskKeyword(vararg candidates: String?): String? {
        for (candidate in candidates) {
            if (candidate.isNullOrBlank()) continue
            val normalized = candidate.replace('_', ' ').replace('-', ' ')
            for ((keyword, regex) in WORD_REGEX_MAP) {
                if (regex.containsMatchIn(normalized)) {
                    return keyword
                }
            }
        }
        return null
    }

    fun evaluateInteraction(
        toolName: String,
        targetCandidates: List<String?>,
        actionDescription: String,
        approvedActions: Set<String>,
        forceHighRisk: Boolean = false
    ): RiskEvaluation {
        val matched = detectHighRiskKeyword(*targetCandidates.toTypedArray())
        val normalizedTarget = targetCandidates
            .firstOrNull { !it.isNullOrBlank() }
            ?.trim()
            ?.lowercase()
            ?.take(80)
            ?: "unknown_target"
        val actionKey = "$toolName:$normalizedTarget"

        if (matched == null && !forceHighRisk) {
            return RiskEvaluation(
                requiresConfirmation = false,
                riskLevel = ToolRiskLevel.MEDIUM,
                actionKey = actionKey
            )
        }

        val alreadyApproved = approvedActions.contains(actionKey)
        if (alreadyApproved) {
            return RiskEvaluation(
                requiresConfirmation = false,
                riskLevel = ToolRiskLevel.HIGH,
                matchedKeyword = matched,
                actionKey = actionKey
            )
        }

        val reasonWord = matched ?: "sensitive submission"
        return RiskEvaluation(
            requiresConfirmation = true,
            riskLevel = ToolRiskLevel.HIGH,
            matchedKeyword = matched,
            actionKey = actionKey,
            confirmationPrompt = "Approve high-risk '$reasonWord' action via $toolName on '$normalizedTarget'?",
            actionSummary = actionDescription
        )
    }
}

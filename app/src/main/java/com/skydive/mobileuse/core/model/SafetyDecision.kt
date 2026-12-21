package com.skydive.mobileuse.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Synchronous policy verdict returned by the SafetyGateEngine before any AgentAction runs.
 */
@Serializable
sealed interface SafetyDecision {

    @Serializable
    @SerialName("allow")
    data class Allow(
        val reason: String? = null,
    ) : SafetyDecision

    @Serializable
    @SerialName("require_confirmation")
    data class RequireConfirmation(
        val reason: String,
        val summary: String,
        val riskLevel: RiskLevel = RiskLevel.MEDIUM,
    ) : SafetyDecision

    @Serializable
    @SerialName("block")
    data class Block(
        val reason: String,
        val ruleId: String? = null,
    ) : SafetyDecision
}

@Serializable
enum class RiskLevel {
    @SerialName("low")
    LOW,

    @SerialName("medium")
    MEDIUM,

    @SerialName("high")
    HIGH,
}

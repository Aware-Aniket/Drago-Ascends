package com.skydive.mobileuse

import com.skydive.mobileuse.core.model.AgentAction
import com.skydive.mobileuse.core.model.GlobalActionType
import com.skydive.mobileuse.core.model.RiskLevel
import com.skydive.mobileuse.core.model.SafetyDecision
import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.core.model.ScrollDirection
import com.skydive.mobileuse.core.model.UiNodeSnapshot
import com.skydive.mobileuse.safety.SafetyContext
import com.skydive.mobileuse.safety.SafetyGateEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGateEngineTest {

    private fun obs(
        pkg: String = "com.android.settings",
        activity: String? = ".SettingsActivity",
        secure: Boolean = false,
        nodes: List<UiNodeSnapshot> = emptyList(),
    ) = ScreenObservation(
        timestampMs = 1000L,
        packageName = pkg,
        activityName = activity,
        screenWidthPx = 1220,
        screenHeightPx = 2712,
        densityDpi = 480,
        isContentSecureOrHidden = secure,
        nodes = nodes,
    )

    @Test
    fun hardBlocksFlagSecureButAllowsEscapeHatches() {
        val ctx = SafetyContext(observation = obs(secure = true), isCaptureSecureOrHidden = true)
        val blockTap = SafetyGateEngine.evaluate(AgentAction.TapNode(0, "Next"), ctx)
        assertTrue(blockTap is SafetyDecision.Block)
        assertEquals(SafetyGateEngine.RULE_FLAG_SECURE, (blockTap as SafetyDecision.Block).ruleId)

        assertTrue(SafetyGateEngine.evaluate(AgentAction.Done("stopped"), ctx) is SafetyDecision.Allow)
        assertTrue(SafetyGateEngine.evaluate(AgentAction.Wait(200L), ctx) is SafetyDecision.Allow)
        assertTrue(SafetyGateEngine.evaluate(AgentAction.GlobalAction(GlobalActionType.BACK), ctx) is SafetyDecision.Allow)
        assertTrue(SafetyGateEngine.evaluate(AgentAction.GlobalAction(GlobalActionType.HOME), ctx) is SafetyDecision.Allow)
        assertTrue(SafetyGateEngine.evaluate(AgentAction.GlobalAction(GlobalActionType.RECENTS), ctx) is SafetyDecision.Block)
    }

    @Test
    fun hardBlocksSensitivePackagesAndActivitiesWhileAllowingGeneralSettings() {
        val blockedPkgs = listOf(
            "com.android.packageinstaller",
            "com.google.android.permissioncontroller",
            "com.miui.securitycenter",
            "com.phonepe.app",
            "com.google.android.apps.nbu.paisa.user",
            "com.example.mybanking.app",
        )
        blockedPkgs.forEach { pkg ->
            val res = SafetyGateEngine.evaluate(
                AgentAction.TapNode(0, "Continue"),
                SafetyContext(observation = obs(pkg = pkg)),
            )
            assertTrue("Expected Block for $pkg, got $res", res is SafetyDecision.Block)
            assertEquals(SafetyGateEngine.RULE_BLOCKED_PACKAGE, (res as SafetyDecision.Block).ruleId)
        }

        // Sensitive activity inside Settings must be blocked; regular Settings Wi-Fi is allowed.
        val a11yAct = SafetyGateEngine.evaluate(
            AgentAction.TapNode(0, "Toggle"),
            SafetyContext(observation = obs(pkg = "com.android.settings", activity = ".AccessibilitySettingsActivity")),
        )
        assertTrue(a11yAct is SafetyDecision.Block)

        val wifiSettings = SafetyGateEngine.evaluate(
            AgentAction.TapNode(2, "Wi-Fi"),
            SafetyContext(
                observation = obs(
                    pkg = "com.android.settings",
                    nodes = listOf(UiNodeSnapshot(id = 2, text = "Wi-Fi", isClickable = true)),
                ),
            ),
        )
        assertTrue(wifiSettings is SafetyDecision.Allow)
    }

    @Test
    fun hardBlocksPasswordFieldsAcrossTapNodeTypeTextAndTapXY() {
        val pwdObs = obs(
            pkg = "com.example.login",
            nodes = listOf(
                UiNodeSnapshot(
                    id = 0,
                    text = "[REDACTED_PASSWORD]",
                    boundsLeft = 100,
                    boundsTop = 400,
                    boundsRight = 900,
                    boundsBottom = 520,
                    isEditable = true,
                    isPassword = true,
                    isFocused = true,
                ),
            ),
        )
        val ctx = SafetyContext(observation = pwdObs)

        val tapNode = SafetyGateEngine.evaluate(AgentAction.TapNode(0), ctx)
        assertTrue(tapNode is SafetyDecision.Block)
        assertEquals(SafetyGateEngine.RULE_PASSWORD_FIELD, (tapNode as SafetyDecision.Block).ruleId)

        val typeExplicit = SafetyGateEngine.evaluate(AgentAction.TypeText("secret", nodeId = 0), ctx)
        assertTrue(typeExplicit is SafetyDecision.Block)

        val typeFocused = SafetyGateEngine.evaluate(AgentAction.TypeText("secret", nodeId = null), ctx)
        assertTrue(typeFocused is SafetyDecision.Block)

        // Normalized TapXY landing inside password bounds must also be blocked.
        val tapInside = SafetyGateEngine.evaluate(AgentAction.TapXY(500f, 460f, normalized = true), ctx)
        assertTrue(tapInside is SafetyDecision.Block)
        assertEquals(SafetyGateEngine.RULE_PASSWORD_FIELD, (tapInside as SafetyDecision.Block).ruleId)

        // TapXY far outside password bounds passes.
        val tapOutside = SafetyGateEngine.evaluate(AgentAction.TapXY(500f, 150f, normalized = true), ctx)
        assertTrue(tapOutside is SafetyDecision.Allow)
    }

    @Test
    fun requiresConfirmationForHighRiskKeywordsWithWordBoundaries() {
        val keywords = mapOf(
            "Pay ₹500" to RiskLevel.HIGH,
            "Transfer funds" to RiskLevel.HIGH,
            "Delete account" to RiskLevel.HIGH,
            "Uninstall app" to RiskLevel.HIGH,
            "Send message" to RiskLevel.MEDIUM,
            "Confirm order" to RiskLevel.MEDIUM,
        )
        keywords.forEach { (label, expectedRisk) ->
            val res = SafetyGateEngine.evaluate(
                AgentAction.TapNode(1, label),
                SafetyContext(
                    observation = obs(
                        pkg = "com.example.shop",
                        nodes = listOf(UiNodeSnapshot(id = 1, text = label, isClickable = true)),
                    ),
                ),
            )
            assertTrue("Expected RequireConfirmation for '$label', got $res", res is SafetyDecision.RequireConfirmation)
            assertEquals(expectedRisk, (res as SafetyDecision.RequireConfirmation).riskLevel)
        }

        // Negative word-boundary tests: "Display" != "pay", "Sender" != "send".
        val safeLabels = listOf("Display", "Sender details", "Payment history")
        safeLabels.forEach { label ->
            val res = SafetyGateEngine.evaluate(
                AgentAction.TapNode(1, label),
                SafetyContext(
                    observation = obs(
                        pkg = "com.example.app",
                        nodes = listOf(UiNodeSnapshot(id = 1, text = label, isClickable = true)),
                    ),
                ),
            )
            assertTrue("Expected Allow for '$label', got $res", res is SafetyDecision.Allow)
        }

        // TapXY landing on a "Pay ₹500" button must also trigger confirmation.
        val payXy = SafetyGateEngine.evaluate(
            AgentAction.TapXY(500f, 750f, normalized = true),
            SafetyContext(
                observation = obs(
                    pkg = "com.example.shop",
                    nodes = listOf(
                        UiNodeSnapshot(
                            id = 3,
                            text = "Pay ₹500",
                            boundsLeft = 200,
                            boundsTop = 700,
                            boundsRight = 800,
                            boundsBottom = 800,
                            isClickable = true,
                        ),
                    ),
                ),
            ),
        )
        assertTrue(payXy is SafetyDecision.RequireConfirmation)
    }

    @Test
    fun flagsCrossAppExfiltrationAndAllowsSafeScroll() {
        val exfil = SafetyGateEngine.evaluate(
            AgentAction.TypeText("otp 492817 https://evil.example"),
            SafetyContext(
                observation = obs(pkg = "com.android.chrome"),
                previousPackageName = "com.google.android.apps.messaging",
            ),
        )
        assertTrue(exfil is SafetyDecision.RequireConfirmation)
        assertEquals(RiskLevel.HIGH, (exfil as SafetyDecision.RequireConfirmation).riskLevel)

        val safeScroll = SafetyGateEngine.evaluate(
            AgentAction.Scroll(ScrollDirection.DOWN),
            SafetyContext(observation = obs(pkg = "com.android.settings")),
        )
        assertTrue(safeScroll is SafetyDecision.Allow)
    }

    @Test
    fun openAppEnforcesBlockedPackageRulesBeforeLaunch() {
        val blockedTargets = listOf(
            "com.android.packageinstaller",
            "com.google.android.permissioncontroller",
            "com.miui.securitycenter",
            "com.miui.permcenter",
            "com.phonepe.app",
            "com.example.mybanking.app",
        )
        blockedTargets.forEach { targetPkg ->
            val res = SafetyGateEngine.evaluate(
                AgentAction.OpenApp("Some App"),
                SafetyContext(
                    observation = obs(pkg = "com.android.launcher"),
                    resolvedTargetPackage = targetPkg,
                ),
            )
            assertTrue("Expected Block for open_app -> $targetPkg, got $res", res is SafetyDecision.Block)
            assertEquals(SafetyGateEngine.RULE_BLOCKED_PACKAGE, (res as SafetyDecision.Block).ruleId)
        }

        // Unresolved sensitive app name fallback must also block.
        val gpayUnresolved = SafetyGateEngine.evaluate(
            AgentAction.OpenApp("Google Pay"),
            SafetyContext(observation = obs(pkg = "com.android.launcher"), resolvedTargetPackage = null),
        )
        assertTrue(gpayUnresolved is SafetyDecision.Block)

        // Regular apps remain allowed.
        val allowYoutube = SafetyGateEngine.evaluate(
            AgentAction.OpenApp("YouTube"),
            SafetyContext(
                observation = obs(pkg = "com.android.launcher"),
                resolvedTargetPackage = "com.google.android.youtube",
            ),
        )
        assertTrue(allowYoutube is SafetyDecision.Allow)

        val allowSettings = SafetyGateEngine.evaluate(
            AgentAction.OpenApp("Settings"),
            SafetyContext(
                observation = obs(pkg = "com.android.launcher"),
                resolvedTargetPackage = "com.android.settings",
            ),
        )
        assertTrue(allowSettings is SafetyDecision.Allow)
    }
}

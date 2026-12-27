package com.drago.ascends

import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.GlobalActionType
import com.drago.ascends.core.model.RiskLevel
import com.drago.ascends.core.model.SafetyDecision
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.core.model.ScrollDirection
import com.drago.ascends.core.model.UiNodeSnapshot
import com.drago.ascends.safety.SafetyContext
import com.drago.ascends.safety.SafetyGateEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGateEngineTest {
    @Test fun modelCannotOperateItsOwnControls() {
        val home = ScreenObservation(0L, packageName = "com.drago.ascends")
        val context = SafetyContext(observation = home)
        val verdict = SafetyGateEngine.evaluate(AgentAction.TapNode(1, "Open Clock"), context)
        assertTrue(verdict is SafetyDecision.Block && verdict.ruleId == SafetyGateEngine.RULE_DASHBOARD)
        assertTrue(SafetyGateEngine.evaluate(AgentAction.OpenApp("Clock"), context) is SafetyDecision.Allow)
    }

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
    fun protectsSecurityCentersOnForegroundLaunchAndScreenSharing() {
        listOf(
            "com.oplus.securitycenter", "com.coloros.safecenter", "com.oplus.safecenter",
            "com.coloros.phonemanager", "com.oplus.phonemanager", "com.other.SafeCenter",
            "com.other.PhoneManager",
        ).forEach { pkg ->
            val screen = obs(pkg = pkg)
            val context = SafetyContext(observation = screen)
            assertFalse(pkg, SafetyGateEngine.canShareScreen(screen))
            assertFalse(pkg, SafetyGateEngine.canAutoResetStuckTouch(context))
            assertTrue(pkg, SafetyGateEngine.evaluate(AgentAction.TapNode(1), context) is SafetyDecision.Block)
            val launch = SafetyGateEngine.evaluate(
                AgentAction.OpenApp("Utility"),
                SafetyContext(observation = obs(), resolvedTargetPackage = pkg),
            )
            assertTrue(pkg, launch is SafetyDecision.Block)
        }
        assertFalse(SafetyGateEngine.canAutoResetStuckTouch(SafetyContext()))
    }

    @Test
    fun requiresConfirmationForCrossAppProviderSecretsAndWithholdsScreen() {
        val context = SafetyContext(observation = obs(pkg = "com.example.notes"), previousPackageName = "com.example.source")
        listOf("sk-sample", "AQ.sample.test", "AIzaFakeCredential", "gsk_FakeCredential", "Bearer token").forEach { secret ->
            val action = AgentAction.TypeText(secret)
            val decision = SafetyGateEngine.evaluate(action, context) as SafetyDecision.RequireConfirmation
            assertEquals(RiskLevel.HIGH, decision.riskLevel)
            assertTrue(decision.reason.contains(SafetyGateEngine.RULE_CROSS_APP_EXFIL))
            assertFalse(decision.summary.contains(secret))
            assertFalse(SafetyGateEngine.canShareScreen(obs(nodes = listOf(UiNodeSnapshot(1, text = secret)))))
        }
    }

    @Test
    fun rejectsStationarySwipesAndUsesOneCoordinateSpaceForPixelTaps() {
        val screen = obs(nodes = listOf(
            UiNodeSnapshot(1, text = "Delete", boundsLeft = 460, boundsTop = 430, boundsRight = 540, boundsBottom = 560),
        ))
        val context = SafetyContext(observation = screen)
        val still = AgentAction.Swipe(500f, 500f, 501f, 501f, normalized = true)
        assertTrue(SafetyGateEngine.evaluate(still, context) is SafetyDecision.Block)
        val tap = AgentAction.TapXY(610f, 1356f, normalized = false)
        assertEquals(500f to 500f, SafetyGateEngine.toNormalizedPoint(tap, screen))
        val decision = SafetyGateEngine.evaluate(tap, context) as SafetyDecision.RequireConfirmation
        assertEquals(RiskLevel.HIGH, decision.riskLevel)
        assertTrue(SafetyGateEngine.evaluate(tap, SafetyContext()) is SafetyDecision.Block)
    }

    @Test
    fun modelSuppliedLabelsCannotValidateUnknownTargetsAndResourceIdsAreInspected() {
        val context = SafetyContext(observation = obs(nodes = listOf(
            UiNodeSnapshot(1, viewIdResourceName = "com.example:id/button_delete_account"),
            UiNodeSnapshot(2),
        )))
        val delete = SafetyGateEngine.evaluate(AgentAction.TapNode(1, "Continue"), context)
        assertEquals(RiskLevel.HIGH, (delete as SafetyDecision.RequireConfirmation).riskLevel)
        assertFalse(delete.summary.contains("Continue"))
        assertTrue(delete.reason.contains("delete"))
        val unlabeled = SafetyGateEngine.evaluate(AgentAction.TapNode(2, "Continue"), context)
        assertTrue(unlabeled is SafetyDecision.RequireConfirmation)
    }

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
                UiNodeSnapshot(
                    id = 1,
                    text = "Back to top",
                    boundsLeft = 200,
                    boundsTop = 100,
                    boundsRight = 800,
                    boundsBottom = 200,
                    isClickable = true,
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

        // TapXY on a safe labeled node outside password bounds passes.
        val tapOutside = SafetyGateEngine.evaluate(AgentAction.TapXY(500f, 150f, normalized = true), ctx)
        assertTrue(tapOutside is SafetyDecision.Allow)

        // TapXY hitting empty space (no accessibility node) fails closed with confirmation.
        val tapEmpty = SafetyGateEngine.evaluate(AgentAction.TapXY(500f, 850f, normalized = true), ctx)
        assertTrue(tapEmpty is SafetyDecision.RequireConfirmation)
        val confirmEmpty = tapEmpty as SafetyDecision.RequireConfirmation
        assertEquals(RiskLevel.MEDIUM, confirmEmpty.riskLevel)
        assertTrue(confirmEmpty.reason.contains(SafetyGateEngine.RULE_UNVERIFIED_TAP_TARGET))
    }

    @Test
    fun requiresConfirmationForUnverifiedTapXYTargets() {
        // 1. Null observation -> unverified coordinate tap requires confirmation.
        val nullObsRes = SafetyGateEngine.evaluate(
            AgentAction.TapXY(500f, 500f, normalized = true),
            SafetyContext(observation = null),
        )
        assertTrue(nullObsRes is SafetyDecision.RequireConfirmation)
        assertEquals(RiskLevel.MEDIUM, (nullObsRes as SafetyDecision.RequireConfirmation).riskLevel)
        assertTrue(nullObsRes.reason.contains(SafetyGateEngine.RULE_UNVERIFIED_TAP_TARGET))

        val screen = obs(
            pkg = "com.example.shop",
            nodes = listOf(
                UiNodeSnapshot(
                    id = 1,
                    text = "   ",
                    contentDescription = "",
                    viewIdResourceName = " ",
                    boundsLeft = 100,
                    boundsTop = 100,
                    boundsRight = 400,
                    boundsBottom = 200,
                    isClickable = true,
                ),
                UiNodeSnapshot(
                    id = 2,
                    text = "Wi-Fi",
                    boundsLeft = 100,
                    boundsTop = 300,
                    boundsRight = 900,
                    boundsBottom = 400,
                    isClickable = true,
                ),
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
        )
        val ctx = SafetyContext(observation = screen)

        // 2. Coordinates matching no node -> RequireConfirmation (RULE_UNVERIFIED_TAP_TARGET).
        val noNodeRes = SafetyGateEngine.evaluate(AgentAction.TapXY(500f, 550f, normalized = true), ctx)
        assertTrue(noNodeRes is SafetyDecision.RequireConfirmation)
        assertEquals(RiskLevel.MEDIUM, (noNodeRes as SafetyDecision.RequireConfirmation).riskLevel)
        assertTrue(noNodeRes.reason.contains(SafetyGateEngine.RULE_UNVERIFIED_TAP_TARGET))

        // 3. Coordinates hitting an unlabeled node -> RequireConfirmation (RULE_UNVERIFIED_TAP_TARGET).
        val unlabeledRes = SafetyGateEngine.evaluate(AgentAction.TapXY(250f, 150f, normalized = true), ctx)
        assertTrue(unlabeledRes is SafetyDecision.RequireConfirmation)
        assertEquals(RiskLevel.MEDIUM, (unlabeledRes as SafetyDecision.RequireConfirmation).riskLevel)
        assertTrue(unlabeledRes.reason.contains(SafetyGateEngine.RULE_UNVERIFIED_TAP_TARGET))

        // 4. Coordinates hitting a safely labeled node ("Wi-Fi") -> Allow.
        val wifiRes = SafetyGateEngine.evaluate(AgentAction.TapXY(500f, 350f, normalized = true), ctx)
        assertTrue(wifiRes is SafetyDecision.Allow)

        // 5. Coordinates hitting "Pay ₹500" -> still RequireConfirmation (RiskLevel.HIGH).
        val payRes = SafetyGateEngine.evaluate(AgentAction.TapXY(500f, 750f, normalized = true), ctx)
        assertTrue(payRes is SafetyDecision.RequireConfirmation)
        assertEquals(RiskLevel.HIGH, (payRes as SafetyDecision.RequireConfirmation).riskLevel)
    }

    @Test
    fun requiresConfirmationForHighRiskKeywordsWithWordBoundaries() {
        val keywords = mapOf(
            "Pay ₹500" to RiskLevel.HIGH,
            "P\u200Bay ₹500" to RiskLevel.HIGH,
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

    @Test
    fun tapSomEnforcesUnknownPasswordHighRiskBlankAndSafeRules() {
        val somObs = obs(
            pkg = "com.android.chrome",
            nodes = listOf(
                UiNodeSnapshot(
                    id = 0,
                    text = "[REDACTED_PASSWORD]",
                    isPassword = true,
                    boundsLeft = 100,
                    boundsTop = 100,
                    boundsRight = 900,
                    boundsBottom = 200,
                ),
            ),
        ).copy(
            somMarks = listOf(
                com.drago.ascends.core.model.SomMark(id = 1, text = "Continue", boundsLeft = 200, boundsTop = 700, boundsRight = 800, boundsBottom = 800),
                com.drago.ascends.core.model.SomMark(id = 2, text = "Pay ₹500", boundsLeft = 200, boundsTop = 500, boundsRight = 800, boundsBottom = 600),
                com.drago.ascends.core.model.SomMark(id = 3, text = "   ", boundsLeft = 200, boundsTop = 300, boundsRight = 800, boundsBottom = 400),
                com.drago.ascends.core.model.SomMark(id = 4, text = "Show", boundsLeft = 200, boundsTop = 120, boundsRight = 400, boundsBottom = 180),
            ),
        )
        val ctx = SafetyContext(observation = somObs)

        // Unknown mark_id -> Block(RULE_INVALID_SOM_MARK).
        val unknown = SafetyGateEngine.evaluate(AgentAction.TapSom(markId = 99), ctx)
        assertTrue(unknown is SafetyDecision.Block)
        assertEquals(SafetyGateEngine.RULE_INVALID_SOM_MARK, (unknown as SafetyDecision.Block).ruleId)

        // Password-node intersection -> Block(RULE_PASSWORD_FIELD).
        val onPwd = SafetyGateEngine.evaluate(AgentAction.TapSom(markId = 4), ctx)
        assertTrue(onPwd is SafetyDecision.Block)
        assertEquals(SafetyGateEngine.RULE_PASSWORD_FIELD, (onPwd as SafetyDecision.Block).ruleId)

        // High-risk OCR text -> RequireConfirmation(HIGH).
        val pay = SafetyGateEngine.evaluate(AgentAction.TapSom(markId = 2), ctx)
        assertTrue(pay is SafetyDecision.RequireConfirmation)
        assertEquals(RiskLevel.HIGH, (pay as SafetyDecision.RequireConfirmation).riskLevel)

        // Blank OCR text with no labeled intersecting node -> RequireConfirmation(MEDIUM).
        val blank = SafetyGateEngine.evaluate(AgentAction.TapSom(markId = 3), ctx)
        assertTrue(blank is SafetyDecision.RequireConfirmation)
        assertEquals(RiskLevel.MEDIUM, (blank as SafetyDecision.RequireConfirmation).riskLevel)
        val guessed = SafetyGateEngine.evaluate(AgentAction.TapSom(markId = 3, label = "Continue"), ctx)
        assertTrue(guessed is SafetyDecision.RequireConfirmation)

        // Safe non-risky OCR text -> Allow.
        val safe = SafetyGateEngine.evaluate(AgentAction.TapSom(markId = 1, label = "Continue"), ctx)
        assertTrue(safe is SafetyDecision.Allow)
    }
}

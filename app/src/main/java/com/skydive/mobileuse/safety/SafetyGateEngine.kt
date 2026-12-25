package com.skydive.mobileuse.safety

import com.skydive.mobileuse.core.model.AgentAction
import com.skydive.mobileuse.core.model.GlobalActionType
import com.skydive.mobileuse.core.model.RiskLevel
import com.skydive.mobileuse.core.model.SafetyDecision
import com.skydive.mobileuse.core.model.ScreenObservation
import com.skydive.mobileuse.core.model.SomMark
import com.skydive.mobileuse.core.model.UiNodeSnapshot

data class SafetyContext(
    val observation: ScreenObservation? = null,
    val isCaptureSecureOrHidden: Boolean = false,
    val previousPackageName: String? = null,
    val userGoalText: String? = null,
    val resolvedTargetPackage: String? = null,
)

/**
 * Deterministic, synchronous safety gate evaluated BEFORE every [AgentAction] can reach
 * GestureExecutor. Precedence: Hard Block > Fail-Closed Confirmation > Allow.
 *
 * All Regex patterns deliberately avoid unescaped `{` / `}` braces for Android ICU safety.
 */
object SafetyGateEngine {

    const val RULE_FLAG_SECURE = "RULE_FLAG_SECURE"
    const val RULE_BLOCKED_PACKAGE = "RULE_BLOCKED_PACKAGE"
    const val RULE_PASSWORD_FIELD = "RULE_PASSWORD_FIELD"
    const val RULE_HIGH_RISK_ACTION = "RULE_HIGH_RISK_ACTION"
    const val RULE_UNVERIFIED_TAP_TARGET = "RULE_UNVERIFIED_TAP_TARGET"
    const val RULE_INVALID_SOM_MARK = "RULE_INVALID_SOM_MARK"
    const val RULE_CROSS_APP_EXFIL = "RULE_CROSS_APP_EXFIL"

    private const val REDACTED_PASSWORD = "[REDACTED_PASSWORD]"

    private val BLOCKED_PACKAGE_EXACT = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.miui.securitycenter",
        "com.miui.permcenter",
        "com.android.keychain",
        "com.android.vpndialogs",
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.csam.icici.bank.imobile",
        "com.snapwork.hdfc",
        "com.axis.mobile",
        "com.sbi.lotusintouch",
        "com.sbi.sbifreedomplus",
        "com.kotak811mobilebankingapp",
        "com.paypal.android.p2pmobile",
        "com.venmo",
        "com.squareup.cash",
    )

    private val BLOCKED_PACKAGE_KEYWORDS = listOf(
        "packageinstaller",
        "permissioncontroller",
        "gms.auth",
        "securitycenter",
        "upi",
        "netbank",
        "banking",
        "mobilebank",
        "paytm",
        "phonepe",
        "bhim",
    )

    private val BLOCKED_ACTIVITY_KEYWORDS = listOf(
        "accessibility",
        "deviceadmin",
        "packageinstaller",
        "installapp",
        "permissionactivity",
        "grantpermissions",
    )

    private val HIGH_RISK_SEVERE_REGEX = Regex(
        "\\b(pay|transfer|delete|uninstall|erase|purchase|checkout|buy\\s+now|place\\s+order|factory\\s+reset)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val HIGH_RISK_MEDIUM_REGEX = Regex(
        "\\b(send|confirm|remove|share|post|upload)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val EXFIL_URL_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
    private val EXFIL_EMAIL_REGEX = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z][A-Za-z]+")
    private val EXFIL_SECRET_REGEX = Regex("\\b(sk-[A-Za-z0-9_\\-]+|Bearer\\s+\\S+)", RegexOption.IGNORE_CASE)

    private val EXTERNAL_APP_KEYWORDS = listOf(
        "chrome",
        "browser",
        "firefox",
        "edge",
        "telegram",
        "whatsapp",
        "discord",
        "slack",
        "gmail",
        "outlook",
        "mail",
    )

    fun evaluate(
        action: AgentAction,
        context: SafetyContext,
    ): SafetyDecision {
        // Safe non-mutating / escape-hatch actions are permitted so the user/agent is never trapped.
        if (isEscapeHatchAction(action)) {
            return SafetyDecision.Allow(reason = "Safe non-mutating / escape-hatch action")
        }

        val obs = context.observation
        val pkg = obs?.packageName?.trim()?.lowercase().orEmpty()
        val activity = obs?.activityName?.trim()?.lowercase().orEmpty()

        // 1. HARD BLOCK: FLAG_SECURE / hidden content.
        if (context.isCaptureSecureOrHidden || obs?.isContentSecureOrHidden == true) {
            return SafetyDecision.Block(
                reason = "Interaction blocked while FLAG_SECURE or hidden content is active.",
                ruleId = RULE_FLAG_SECURE,
            )
        }

        // 2. HARD BLOCK: Blocked sensitive packages & activities (current screen).
        val blockedReason = checkBlockedPackageOrActivity(pkg, activity)
        if (blockedReason != null) {
            return SafetyDecision.Block(
                reason = blockedReason,
                ruleId = RULE_BLOCKED_PACKAGE,
            )
        }

        // 2b. HARD BLOCK: OpenApp target package (resolved prior to evaluation) or sensitive app name.
        if (action is AgentAction.OpenApp) {
            val targetBlock = checkOpenAppTarget(action.appName, context.resolvedTargetPackage)
            if (targetBlock != null) {
                return SafetyDecision.Block(
                    reason = targetBlock,
                    ruleId = RULE_BLOCKED_PACKAGE,
                )
            }
        }

        // 2c. HARD BLOCK: Unknown / hallucinated SoM mark_id (cannot resolve to valid coordinates).
        if (action is AgentAction.TapSom && resolveSomMark(action.markId, obs) == null) {
            return SafetyDecision.Block(
                reason = "Unknown SoM mark id=${action.markId} ($RULE_INVALID_SOM_MARK).",
                ruleId = RULE_INVALID_SOM_MARK,
            )
        }

        // 3. HARD BLOCK: Password / credential fields (including TapXY and TapSom hit-testing).
        val passwordBlock = checkPasswordTarget(action, obs)
        if (passwordBlock != null) {
            return SafetyDecision.Block(
                reason = passwordBlock,
                ruleId = RULE_PASSWORD_FIELD,
            )
        }

        // 4. FAIL-CLOSED CONFIRMATION: High-risk action keywords (pay, transfer, delete, uninstall, send, confirm).
        val highRiskConfirm = checkHighRiskKeywords(action, obs)
        if (highRiskConfirm != null) {
            return highRiskConfirm
        }

        // 5. FAIL-CLOSED CONFIRMATION: Cross-app exfiltration risk.
        val exfilConfirm = checkCrossAppExfiltration(action, context)
        if (exfilConfirm != null) {
            return exfilConfirm
        }

        return SafetyDecision.Allow(reason = "Passed all synchronous safety checks")
    }

    /**
     * Guard for automatic (non-user-initiated) 2-finger stuck-touch recovery gestures.
     * Refuses to dispatch while FLAG_SECURE / hidden content is active or while a blocked
     * package or activity is in the foreground.
     */
    fun canAutoResetStuckTouch(context: SafetyContext): Boolean {
        val obs = context.observation
        if (context.isCaptureSecureOrHidden || obs?.isContentSecureOrHidden == true) {
            return false
        }
        val pkg = obs?.packageName?.trim()?.lowercase().orEmpty()
        val activity = obs?.activityName?.trim()?.lowercase().orEmpty()
        return checkBlockedPackageOrActivity(pkg, activity) == null
    }

    private fun isEscapeHatchAction(action: AgentAction): Boolean = when (action) {
        is AgentAction.Done,
        is AgentAction.Wait,
        -> true
        is AgentAction.GlobalAction ->
            action.actionType == GlobalActionType.BACK || action.actionType == GlobalActionType.HOME
        else -> false
    }

    private val BLOCKED_APP_NAME_KEYWORDS = listOf(
        "package installer",
        "permission controller",
        "security center",
        "google pay",
        "gpay",
        "phonepe",
        "paytm",
        "bhim",
    )

    private fun checkOpenAppTarget(appName: String, resolvedPkg: String?): String? {
        val normPkg = resolvedPkg?.trim()?.lowercase().orEmpty()
        if (normPkg.isNotEmpty()) {
            val pkgBlock = checkBlockedPackageOrActivity(normPkg, "")
            if (pkgBlock != null) return "Cannot open blocked app: $pkgBlock"
        }
        val normName = appName.trim().lowercase()
        val matchedLabel = BLOCKED_APP_NAME_KEYWORDS.firstOrNull { kw -> normName.contains(kw) }
        if (matchedLabel != null) {
            return "Blocked sensitive app request ($matchedLabel): \"$appName\""
        }
        val matchedPkgKw = BLOCKED_PACKAGE_KEYWORDS.firstOrNull { kw -> normName.contains(kw) }
        if (matchedPkgKw != null) {
            return "Blocked sensitive app request ($matchedPkgKw): \"$appName\""
        }
        return null
    }

    private fun checkBlockedPackageOrActivity(pkg: String, activity: String): String? {
        if (pkg.isNotEmpty()) {
            if (pkg in BLOCKED_PACKAGE_EXACT) {
                return "Blocked sensitive package: $pkg"
            }
            val matchedKw = BLOCKED_PACKAGE_KEYWORDS.firstOrNull { kw -> pkg.contains(kw) }
            if (matchedKw != null) {
                return "Blocked sensitive package ($matchedKw): $pkg"
            }
        }
        if (activity.isNotEmpty()) {
            val matchedAct = BLOCKED_ACTIVITY_KEYWORDS.firstOrNull { kw -> activity.contains(kw) }
            if (matchedAct != null) {
                return "Blocked sensitive activity ($matchedAct): $activity"
            }
        }
        return null
    }

    private fun checkPasswordTarget(
        action: AgentAction,
        obs: ScreenObservation?,
    ): String? {
        val nodes = obs?.nodes.orEmpty()
        return when (action) {
            is AgentAction.TapNode -> {
                val target = nodes.firstOrNull { it.id == action.nodeId }
                if (target != null && (target.isPassword || target.text == REDACTED_PASSWORD)) {
                    "Refusing to tap password/credential field (nodeId=${action.nodeId})."
                } else {
                    null
                }
            }
            is AgentAction.TypeText -> {
                val target = if (action.nodeId != null) {
                    nodes.firstOrNull { it.id == action.nodeId }
                } else {
                    nodes.firstOrNull { it.isFocused }
                }
                if (target != null && (target.isPassword || target.text == REDACTED_PASSWORD)) {
                    "Refusing to type into password/credential field (nodeId=${target.id})."
                } else {
                    null
                }
            }
            is AgentAction.TapSom -> {
                val mark = resolveSomMark(action.markId, obs) ?: return null
                val hitPwd = nodes.firstOrNull { node ->
                    (node.isPassword || node.text == REDACTED_PASSWORD) && node.containsPoint(mark.centerX, mark.centerY)
                }
                if (hitPwd != null) {
                    "Refusing TapSom mark=${action.markId} (${mark.centerX}, ${mark.centerY}) intersecting password field (nodeId=${hitPwd.id})."
                } else {
                    null
                }
            }
            is AgentAction.TapXY -> {
                val (normX, normY) = toNormalizedPoint(action, obs)
                val hitPwd = nodes.firstOrNull { node ->
                    (node.isPassword || node.text == REDACTED_PASSWORD) && node.containsPoint(normX, normY)
                }
                if (hitPwd != null) {
                    "Refusing TapXY ($normX, $normY) intersecting password field (nodeId=${hitPwd.id})."
                } else {
                    null
                }
            }
            else -> null
        }
    }

    private fun checkHighRiskKeywords(
        action: AgentAction,
        obs: ScreenObservation?,
    ): SafetyDecision.RequireConfirmation? {
        val nodes = obs?.nodes.orEmpty()
        val inspectedText = when (action) {
            is AgentAction.TapNode -> {
                val target = nodes.firstOrNull { it.id == action.nodeId }
                listOfNotNull(
                    action.label,
                    target?.text,
                    target?.contentDescription,
                    target?.viewIdResourceName?.substringAfterLast('/'),
                ).joinToString(" ")
            }
            is AgentAction.TapSom -> {
                val mark = resolveSomMark(action.markId, obs) ?: return null
                val hitNodes = nodes.filter { it.containsPoint(mark.centerX, mark.centerY) }
                val nodeLabels = hitNodes.flatMap { node ->
                    listOfNotNull(node.text, node.contentDescription, node.viewIdResourceName?.substringAfterLast('/'))
                }
                val combined = (listOfNotNull(action.label, mark.text) + nodeLabels)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                if (combined.isBlank()) {
                    val pkgLabel = obs?.packageName ?: "active app"
                    return SafetyDecision.RequireConfirmation(
                        reason = "Unverified SoM mark target (blank OCR label at mark ${action.markId}) ($RULE_UNVERIFIED_TAP_TARGET).",
                        summary = "${summarizeAction(action)} in $pkgLabel",
                        riskLevel = RiskLevel.MEDIUM,
                    )
                }
                combined
            }
            is AgentAction.TapXY -> {
                val (normX, normY) = toNormalizedPoint(action, obs)
                val hitNodes = nodes.filter { it.containsPoint(normX, normY) }
                val labelText = hitNodes.flatMap { node ->
                    listOfNotNull(node.text, node.contentDescription, node.viewIdResourceName?.substringAfterLast('/'))
                }.joinToString(" ")
                if (obs == null || hitNodes.isEmpty() || labelText.isBlank()) {
                    val pkgLabel = obs?.packageName ?: "active app"
                    return SafetyDecision.RequireConfirmation(
                        reason = "Unverified coordinate tap target (no labeled accessibility node at x,y) ($RULE_UNVERIFIED_TAP_TARGET).",
                        summary = "${summarizeAction(action)} in $pkgLabel",
                        riskLevel = RiskLevel.MEDIUM,
                    )
                }
                labelText
            }
            is AgentAction.TypeText -> {
                val target = action.nodeId?.let { id -> nodes.firstOrNull { it.id == id } }
                if (action.submit) {
                    listOfNotNull(action.text, target?.text, target?.contentDescription).joinToString(" ")
                } else {
                    listOfNotNull(target?.text, target?.contentDescription).joinToString(" ")
                }
            }
            else -> ""
        }

        if (inspectedText.isBlank()) return null

        val severe = HIGH_RISK_SEVERE_REGEX.find(inspectedText)?.value
        if (severe != null) {
            val pkgLabel = obs?.packageName ?: "active app"
            return SafetyDecision.RequireConfirmation(
                reason = "High-risk keyword \"$severe\" detected ($RULE_HIGH_RISK_ACTION).",
                summary = "${summarizeAction(action)} in $pkgLabel",
                riskLevel = RiskLevel.HIGH,
            )
        }

        val medium = HIGH_RISK_MEDIUM_REGEX.find(inspectedText)?.value
        if (medium != null) {
            val pkgLabel = obs?.packageName ?: "active app"
            return SafetyDecision.RequireConfirmation(
                reason = "Confirmation keyword \"$medium\" detected ($RULE_HIGH_RISK_ACTION).",
                summary = "${summarizeAction(action)} in $pkgLabel",
                riskLevel = RiskLevel.MEDIUM,
            )
        }

        return null
    }

    private fun checkCrossAppExfiltration(
        action: AgentAction,
        context: SafetyContext,
    ): SafetyDecision.RequireConfirmation? {
        if (action !is AgentAction.TypeText) return null
        val prevPkg = context.previousPackageName?.trim()?.lowercase().orEmpty()
        val currPkg = context.observation?.packageName?.trim()?.lowercase().orEmpty()
        val switchedApps = prevPkg.isNotEmpty() && currPkg.isNotEmpty() && prevPkg != currPkg
        if (!switchedApps) return null

        val typed = action.text
        val hasSensitivePayload = EXFIL_URL_REGEX.containsMatchIn(typed) ||
            EXFIL_EMAIL_REGEX.containsMatchIn(typed) ||
            EXFIL_SECRET_REGEX.containsMatchIn(typed) ||
            hasDigitRun(typed, minLength = 6)
        val targetsExternalApp = EXTERNAL_APP_KEYWORDS.any { kw -> currPkg.contains(kw) }

        if (hasSensitivePayload || (targetsExternalApp && typed.length >= 6)) {
            return SafetyDecision.RequireConfirmation(
                reason = "Potential cross-app data exfiltration from $prevPkg to $currPkg ($RULE_CROSS_APP_EXFIL).",
                summary = "Type text (${typed.length} chars) into $currPkg after leaving $prevPkg",
                riskLevel = RiskLevel.HIGH,
            )
        }
        return null
    }

    private fun toNormalizedPoint(
        action: AgentAction.TapXY,
        obs: ScreenObservation?,
    ): Pair<Float, Float> {
        if (action.normalized || obs == null || obs.screenWidthPx <= 0 || obs.screenHeightPx <= 0) {
            return action.x to action.y
        }
        val nx = (action.x / obs.screenWidthPx.toFloat()) * 1000f
        val ny = (action.y / obs.screenHeightPx.toFloat()) * 1000f
        return nx to ny
    }

    private fun UiNodeSnapshot.containsPoint(x: Float, y: Float): Boolean =
        x >= boundsLeft.toFloat() &&
            x <= boundsRight.toFloat() &&
            y >= boundsTop.toFloat() &&
            y <= boundsBottom.toFloat()

    private fun hasDigitRun(text: String, minLength: Int): Boolean {
        var run = 0
        for (ch in text) {
            if (ch in '0'..'9') {
                run += 1
                if (run >= minLength) return true
            } else {
                run = 0
            }
        }
        return false
    }

    fun resolveSomMark(markId: Int, obs: ScreenObservation?): SomMark? =
        obs?.somMarks?.firstOrNull { it.id == markId }

    fun summarizeAction(action: AgentAction): String = when (action) {
        is AgentAction.TapNode -> "Tap node ${action.nodeId}${action.label?.let { " (\"$it\")" }.orEmpty()}"
        is AgentAction.TapSom -> "Tap SoM #${action.markId}${action.label?.let { " (\"$it\")" }.orEmpty()}"
        is AgentAction.TapXY -> "Tap (${action.x.toInt()}, ${action.y.toInt()})"
        is AgentAction.TypeText -> "Type text (${action.text.length} chars)"
        is AgentAction.Swipe -> "Swipe (${action.startX.toInt()},${action.startY.toInt()})→(${action.endX.toInt()},${action.endY.toInt()})"
        is AgentAction.Scroll -> "Scroll ${action.direction.name.lowercase()}"
        is AgentAction.GlobalAction -> "Global ${action.actionType.name.lowercase()}"
        is AgentAction.OpenApp -> "Open app \"${action.appName}\""
        is AgentAction.AnnotateScreen -> "Annotate screen (${action.annotations.size})"
        is AgentAction.Wait -> "Wait ${action.durationMs}ms"
        is AgentAction.Done -> "Done: ${action.summary}"
    }
}

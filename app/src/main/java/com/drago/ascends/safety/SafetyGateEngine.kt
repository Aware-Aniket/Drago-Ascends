package com.drago.ascends.safety

import com.drago.ascends.core.model.AgentAction
import com.drago.ascends.core.model.GlobalActionType
import com.drago.ascends.core.model.RiskLevel
import com.drago.ascends.core.model.SafetyDecision
import com.drago.ascends.core.model.ScreenObservation
import com.drago.ascends.core.model.SomMark
import com.drago.ascends.core.model.UiNodeSnapshot
import kotlin.math.hypot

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
    const val DASHBOARD_PACKAGE = "com.drago.ascends"
    const val RULE_DASHBOARD = "RULE_DASHBOARD"

    const val RULE_FLAG_SECURE = "RULE_FLAG_SECURE"
    const val RULE_BLOCKED_PACKAGE = "RULE_BLOCKED_PACKAGE"
    const val RULE_PASSWORD_FIELD = "RULE_PASSWORD_FIELD"
    const val RULE_HIGH_RISK_ACTION = "RULE_HIGH_RISK_ACTION"
    const val RULE_UNVERIFIED_TAP_TARGET = "RULE_UNVERIFIED_TAP_TARGET"
    const val RULE_INVALID_SOM_MARK = "RULE_INVALID_SOM_MARK"
    const val RULE_INVALID_GESTURE = "RULE_INVALID_GESTURE"
    const val RULE_SCREEN_CHANGED = "RULE_SCREEN_CHANGED"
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
        "com.oplus.securitycenter",
        "com.coloros.safecenter",
        "com.oplus.safecenter",
        "com.coloros.phonemanager",
        "com.oplus.phonemanager",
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
        "safecenter",
        "phonemanager",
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

        // The agent must never steer itself, change its credentials or approve its own prompts.
        if (pkg == DASHBOARD_PACKAGE && action !is AgentAction.OpenApp &&
            action !is AgentAction.GlobalAction && action !is AgentAction.AnnotateScreen
        ) {
            return SafetyDecision.Block("Drago cannot operate its own controls. Open the target app first.", RULE_DASHBOARD)
        }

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

        // A stationary swipe would be dispatched by Android as a tap or long press.
        if (action is AgentAction.Swipe) {
            val swipe = normalizedSwipe(action, obs)
            if (swipe == null || hypot(swipe.endX - swipe.startX, swipe.endY - swipe.startY) < 20f) {
                return SafetyDecision.Block("Swipe is too short or has no screen bounds.", RULE_INVALID_GESTURE)
            }
        }
        if (action is AgentAction.TapXY && !action.normalized && !hasScreenBounds(obs)) {
            return SafetyDecision.Block("Screen bounds required for pixel taps.", RULE_INVALID_GESTURE)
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

    /** Guard both text and screenshot transmission before a model can see the screen. */
    fun canShareScreen(obs: ScreenObservation): Boolean {
        if (obs.isContentSecureOrHidden) return false
        val pkg = obs.packageName?.trim()?.lowercase().orEmpty()
        if (pkg.isEmpty() || pkg == "unknown" || pkg == DASHBOARD_PACKAGE) return false
        val activity = obs.activityName?.trim()?.lowercase().orEmpty()
        if (checkBlockedPackageOrActivity(pkg, activity) != null) return false
        val hasSensitiveNode = obs.nodes.any { node ->
            node.isPassword || node.text == REDACTED_PASSWORD ||
                CredentialRedactor.containsSecret(node.text.orEmpty()) ||
                CredentialRedactor.containsSecret(node.contentDescription.orEmpty())
        }
        if (hasSensitiveNode) return false
        return obs.somMarks.none { CredentialRedactor.containsSecret(it.text) }
    }

    /** No automatic recovery gesture without a known safe foreground app. */
    fun canAutoResetStuckTouch(context: SafetyContext): Boolean {
        val obs = context.observation ?: return false
        return !context.isCaptureSecureOrHidden && canShareScreen(obs)
    }

    /**
     * Revalidate against the latest accessibility tree. OCR coordinates belong to the original
     * frame, so also compare all accessibility nodes under that point before using them.
     */
    internal fun recheck(
        action: AgentAction,
        context: SafetyContext,
        decision: SafetyDecision,
        live: ScreenObservation?,
    ): SafetyDecision.Block? {
        val changed = SafetyDecision.Block("The screen changed. Check the target and try again.", RULE_SCREEN_CHANGED)
        val previous = context.observation ?: return changed
        if (live == null || live.packageName.isNullOrBlank() || live.packageName == "unknown") return changed
        if (previous.packageName != live.packageName ||
            previous.screenWidthPx != live.screenWidthPx || previous.screenHeightPx != live.screenHeightPx ||
            (previous.activityName != null && live.activityName != null && previous.activityName != live.activityName)
        ) return changed

        val fresh = if (action is AgentAction.TapSom && live.somMarks.isEmpty()) {
            live.copy(somMarks = previous.somMarks)
        } else live
        val currentDecision = evaluate(action, context.copy(observation = fresh))
        if (currentDecision is SafetyDecision.Block) return currentDecision
        if (decision != currentDecision) return changed

        fun sameNode(id: Int?): Boolean {
            val old = previous.nodes.firstOrNull { if (id == null) it.isFocused else it.id == id } ?: return false
            return old.isEnabled && fresh.nodes.firstOrNull { it.id == old.id } == old
        }
        fun samePoint(x: Float, y: Float): Boolean =
            previous.nodes.filter { it.containsPoint(x, y) } == fresh.nodes.filter { it.containsPoint(x, y) }

        val sameTarget = when (action) {
            is AgentAction.TapNode -> sameNode(action.nodeId)
            is AgentAction.TypeText -> sameNode(action.nodeId)
            is AgentAction.TapXY -> {
                val (x, y) = toNormalizedPoint(action, previous)
                samePoint(x, y)
            }
            is AgentAction.TapSom -> {
                val mark = resolveSomMark(action.markId, previous) ?: return changed
                mark == resolveSomMark(action.markId, fresh) && samePoint(mark.centerX, mark.centerY)
            }
            else -> true
        }
        return if (sameTarget) null else changed
    }

    internal fun isEscapeHatchAction(action: AgentAction): Boolean = when (action) {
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
        "safe center",
        "phone manager",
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
                val observed = listOfNotNull(
                    target?.text,
                    target?.contentDescription,
                    target?.viewIdResourceName?.substringAfterLast('/'),
                ).joinToString(" ")
                if (observed.isBlank()) {
                    return SafetyDecision.RequireConfirmation(
                        reason = "This control has no readable label. ($RULE_UNVERIFIED_TAP_TARGET)",
                        summary = "Tap an unlabeled control in ${obs?.packageName ?: "the active app"}?",
                        riskLevel = RiskLevel.MEDIUM,
                    )
                }
                listOfNotNull(observed, action.label).joinToString(" ")
            }
            is AgentAction.TapSom -> {
                val mark = resolveSomMark(action.markId, obs) ?: return null
                val hitNodes = nodes.filter { it.containsPoint(mark.centerX, mark.centerY) }
                val nodeLabels = hitNodes.flatMap { node ->
                    listOfNotNull(node.text, node.contentDescription, node.viewIdResourceName?.substringAfterLast('/'))
                }
                // A model-supplied label is never evidence that an unlabeled target is safe.
                val observed = (listOf(mark.text) + nodeLabels)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                if (observed.isBlank()) {
                    val pkgLabel = obs?.packageName ?: "active app"
                    return SafetyDecision.RequireConfirmation(
                        reason = "The text at this position could not be verified. ($RULE_UNVERIFIED_TAP_TARGET)",
                        summary = "Tap an unlabeled area in $pkgLabel?",
                        riskLevel = RiskLevel.MEDIUM,
                    )
                }
                listOfNotNull(observed, action.label).joinToString(" ")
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
                        reason = "No labeled control was found at this position. ($RULE_UNVERIFIED_TAP_TARGET)",
                        summary = "${summarizeAction(action)} in $pkgLabel?",
                        riskLevel = RiskLevel.MEDIUM,
                    )
                }
                labelText
            }
            is AgentAction.TypeText -> {
                val target = if (action.nodeId == null) {
                    nodes.firstOrNull { it.isFocused }
                } else {
                    nodes.firstOrNull { it.id == action.nodeId }
                }
                if (action.submit) {
                    listOfNotNull(action.text, target?.text, target?.contentDescription).joinToString(" ")
                } else {
                    listOfNotNull(target?.text, target?.contentDescription).joinToString(" ")
                }
            }
            else -> ""
        }

        if (inspectedText.isBlank()) return null

        // Resource IDs commonly use labels such as "button_delete_account".
        val searchable = PromptSanitizer.removeControlCharacters(inspectedText).replace('_', ' ')
        val severe = HIGH_RISK_SEVERE_REGEX.find(searchable)?.value
        val keyword = severe ?: HIGH_RISK_MEDIUM_REGEX.find(searchable)?.value ?: return null
        // A model-supplied label could contradict the actual button. Show only the risk term.
        val target = obs?.packageName ?: "the active app"
        val verb = if (action is AgentAction.TypeText) "Enter text" else "Tap this control"
        return SafetyDecision.RequireConfirmation(
            reason = "This action may involve “$keyword”. ($RULE_HIGH_RISK_ACTION)",
            summary = "$verb in $target?",
            riskLevel = if (severe != null) RiskLevel.HIGH else RiskLevel.MEDIUM,
        )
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
            CredentialRedactor.containsSecret(typed) ||
            hasDigitRun(typed, minLength = 6)
        val targetsExternalApp = EXTERNAL_APP_KEYWORDS.any { kw -> currPkg.contains(kw) }

        if (hasSensitivePayload || (targetsExternalApp && typed.length >= 6)) {
            return SafetyDecision.RequireConfirmation(
                reason = "This could share private information from $prevPkg. ($RULE_CROSS_APP_EXFIL)",
                summary = "Enter ${typed.length} characters in $currPkg?",
                riskLevel = RiskLevel.HIGH,
            )
        }
        return null
    }

    private fun hasScreenBounds(obs: ScreenObservation?): Boolean =
        obs != null && obs.screenWidthPx > 0 && obs.screenHeightPx > 0

    internal fun normalizedSwipe(action: AgentAction.Swipe, obs: ScreenObservation?): AgentAction.Swipe? {
        if (action.normalized) return action
        if (obs == null || !hasScreenBounds(obs)) return null
        return action.copy(
            startX = action.startX / obs.screenWidthPx * 1000f,
            startY = action.startY / obs.screenHeightPx * 1000f,
            endX = action.endX / obs.screenWidthPx * 1000f,
            endY = action.endY / obs.screenHeightPx * 1000f,
            normalized = true,
        )
    }

    internal fun toNormalizedPoint(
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

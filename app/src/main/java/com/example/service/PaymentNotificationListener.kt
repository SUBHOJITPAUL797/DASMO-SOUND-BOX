package com.example.service

import android.app.Notification
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.di.AppModule
import com.example.domain.model.PaymentEvent
import com.example.domain.model.SourceType
import com.example.domain.parser.PaymentParser
import com.example.util.KnownPaymentApps
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface NotificationEvaluationResult {
    data object IgnoredDisabled : NotificationEvaluationResult
    data object IgnoredFlags : NotificationEvaluationResult
    data object IgnoredAppFilter : NotificationEvaluationResult
    data object IgnoredNotCreditPayment : NotificationEvaluationResult
    data object SkippedL1Duplicate : NotificationEvaluationResult
    data class Accepted(val event: PaymentEvent) : NotificationEvaluationResult
}

class PaymentNotificationListener : NotificationListenerService() {

    companion object {
        private const val TAG = "SoundBoxListener"
        private const val GROUP_ECHO_WINDOW_MS = 15_000L
        private const val SUMMARY_FIRST_ECHO_WINDOW_MS = 3_000L

        @Volatile
        var isConnected: Boolean = false
            private set

        private val recentNotificationSignatures = java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Long>(100, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
                    return size > 250
                }
            }
        )

        private val recentChildAcceptedKeys = java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Long>(100, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
                    return size > 150
                }
            }
        )

        private val recentSummaryAcceptedKeys = java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Long>(100, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
                    return size > 150
                }
            }
        )

        private val seenInboxLines = java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Long>(150, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
                    return size > 300
                }
            }
        )

        fun clearSignatureCacheForTesting() {
            synchronized(recentNotificationSignatures) {
                recentNotificationSignatures.clear()
            }
            synchronized(recentChildAcceptedKeys) {
                recentChildAcceptedKeys.clear()
            }
            synchronized(recentSummaryAcceptedKeys) {
                recentSummaryAcceptedKeys.clear()
            }
            synchronized(seenInboxLines) {
                seenInboxLines.clear()
            }
        }

        fun checkAndRecordL1Signature(signature: String, nowMs: Long = System.currentTimeMillis()): Boolean {
            synchronized(recentNotificationSignatures) {
                recentNotificationSignatures.entries.removeIf { nowMs - it.value > 45000L }
                if (recentNotificationSignatures.containsKey(signature)) {
                    return true
                }
                recentNotificationSignatures[signature] = nowMs
                return false
            }
        }

        private fun checkGroupSummaryEcho(contentKey: String, isGroupSummary: Boolean, nowMs: Long): Boolean {
            if (isGroupSummary) {
                synchronized(recentChildAcceptedKeys) {
                    recentChildAcceptedKeys.entries.removeIf { nowMs - it.value > GROUP_ECHO_WINDOW_MS }
                    if (recentChildAcceptedKeys.containsKey(contentKey)) {
                        return true
                    }
                }
                synchronized(recentSummaryAcceptedKeys) {
                    recentSummaryAcceptedKeys.entries.removeIf { nowMs - it.value > SUMMARY_FIRST_ECHO_WINDOW_MS }
                    recentSummaryAcceptedKeys[contentKey] = nowMs
                }
            } else {
                synchronized(recentSummaryAcceptedKeys) {
                    recentSummaryAcceptedKeys.entries.removeIf { nowMs - it.value > SUMMARY_FIRST_ECHO_WINDOW_MS }
                    if (recentSummaryAcceptedKeys.containsKey(contentKey)) {
                        return true
                    }
                }
                synchronized(recentChildAcceptedKeys) {
                    recentChildAcceptedKeys.entries.removeIf { nowMs - it.value > GROUP_ECHO_WINDOW_MS }
                    recentChildAcceptedKeys[contentKey] = nowMs
                }
            }
            return false
        }

        private fun isUnseenInboxLineAndRecord(lineKey: String, nowMs: Long): Boolean {
            synchronized(seenInboxLines) {
                seenInboxLines.entries.removeIf { nowMs - it.value > 10 * 60_000L }
                if (seenInboxLines.containsKey(lineKey)) {
                    return false
                }
                seenInboxLines[lineKey] = nowMs
                return true
            }
        }

        fun rebindIfDisconnected(context: android.content.Context) {
            if (isConnected) return
            val componentName = ComponentName(context, PaymentNotificationListener::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    requestRebind(componentName)
                    Log.d(TAG, "Requested rebind for PaymentNotificationListener")
                }
            } catch (e: Throwable) {
                try {
                    val pm = context.packageManager
                    pm.setComponentEnabledSetting(
                        componentName,
                        android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        android.content.pm.PackageManager.DONT_KILL_APP
                    )
                    pm.setComponentEnabledSetting(
                        componentName,
                        android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        android.content.pm.PackageManager.DONT_KILL_APP
                    )
                    Log.d(TAG, "Notification listener rebind component toggled successfully")
                } catch (e2: Throwable) {
                    Log.w(TAG, "Component toggle rebind failed: ${e2.message}")
                }
            }
        }
    }

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Unhandled coroutine error in NotificationListener: ${throwable.message}", throwable)
    }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + exceptionHandler)

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        Log.d(TAG, "SoundBox Payment Notification Listener connected successfully")
        scope.launch {
            try {
                AppModule.getOrInit(applicationContext)
                val settings = try {
                    AppModule.settingsRepository?.getSettings()?.first()
                } catch (_: Throwable) {
                    AppModule.settingsRepository?.getLatestSettings()
                }
                if (settings != null && (settings.isEnabled || settings.appLockEnabled) && !SoundBoxForegroundService.isRunning) {
                    SoundBoxForegroundService.start(applicationContext)
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Failed to ensure service on listener connect: ${e.message}")
            }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
        Log.w(TAG, "SoundBox Payment Notification Listener disconnected - attempting rebind")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                requestRebind(ComponentName(this, PaymentNotificationListener::class.java))
            } catch (e: Throwable) {
                Log.w(TAG, "Failed requestRebind: ${e.message}")
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val packageName = sbn.packageName ?: return

        scope.launch {
            try {
                AppModule.getOrInit(applicationContext)
                val settings = try {
                    AppModule.settingsRepository?.getSettings()?.first()
                } catch (_: Throwable) {
                    null
                } ?: AppModule.settingsRepository?.getLatestSettings() ?: return@launch

                when (val eval = evaluateStatusBarNotification(sbn, packageName, settings)) {
                    is NotificationEvaluationResult.Accepted -> {
                        val hasSubscriber = (AppModule.paymentEventBus?.events?.subscriptionCount?.value ?: 0) > 0
                        if ((!SoundBoxForegroundService.isRunning || !hasSubscriber) && settings.isEnabled) {
                            val started = SoundBoxForegroundService.start(applicationContext, eval.event)
                            if (!started) {
                                Log.w(TAG, "ForegroundService start blocked/failed; using direct fallback pipeline")
                                SoundBoxForegroundService.processPaymentEvent(applicationContext, eval.event)
                            }
                        } else {
                            val bus = AppModule.paymentEventBus
                            if (bus != null) {
                                bus.emit(eval.event)
                            } else {
                                SoundBoxForegroundService.processPaymentEvent(applicationContext, eval.event)
                            }
                        }
                    }
                    NotificationEvaluationResult.SkippedL1Duplicate -> {
                        Log.d(TAG, "Duplicate notification signature skipped for $packageName")
                    }
                    NotificationEvaluationResult.IgnoredDisabled,
                    NotificationEvaluationResult.IgnoredFlags,
                    NotificationEvaluationResult.IgnoredAppFilter,
                    NotificationEvaluationResult.IgnoredNotCreditPayment -> Unit
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Error in onNotificationPosted: ${e.message}", e)
            }
        }
    }

    private fun extractPersonName(bundle: Bundle): String? {
        bundle.getCharSequence("sender")?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                bundle.getParcelable("sender_person", android.app.Person::class.java)
            } else {
                @Suppress("DEPRECATION")
                bundle.getParcelable<android.app.Person>("sender_person")
            }
            person?.name?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun extractTextLines(extras: Bundle): List<String> {
        val raw = extras.get(Notification.EXTRA_TEXT_LINES) ?: return emptyList()
        val lines = mutableListOf<String>()
        when (raw) {
            is Array<*> -> {
                for (item in raw) {
                    val str = item?.toString()?.trim()
                    if (!str.isNullOrBlank()) lines.add(str)
                }
            }
            is Iterable<*> -> {
                for (item in raw) {
                    val str = item?.toString()?.trim()
                    if (!str.isNullOrBlank()) lines.add(str)
                }
            }
        }
        return lines
    }

    internal fun evaluateStatusBarNotification(
        sbn: StatusBarNotification,
        packageName: String,
        settings: com.example.domain.model.AppSettings,
        nowMs: Long = System.currentTimeMillis()
    ): NotificationEvaluationResult {
        if (!settings.isEnabled || !settings.notificationDetectionEnabled) {
            return NotificationEvaluationResult.IgnoredDisabled
        }
        if (settings.disabledAppPackages.contains(packageName)) {
            return NotificationEvaluationResult.IgnoredAppFilter
        }

        val notification = sbn.notification ?: return NotificationEvaluationResult.IgnoredFlags
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) {
            return NotificationEvaluationResult.IgnoredFlags
        }
        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val extras = notification.extras ?: return NotificationEvaluationResult.IgnoredFlags

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
        val bigTitle = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()?.trim() ?: ""
        val conversationTitle = extras.getCharSequence("android.conversationTitle")?.toString()?.trim() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim() ?: ""
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim() ?: ""
        val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.trim() ?: ""
        val infoText = extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()?.trim() ?: ""
        val tickerText = notification.tickerText?.toString()?.trim() ?: ""
        val rawLines = extractTextLines(extras)

        val fallbackTitle = when {
            conversationTitle.isNotBlank() -> conversationTitle
            title.isNotBlank() -> title
            bigTitle.isNotBlank() -> bigTitle
            else -> null
        }

        // Dedicated path for Bank Email Alerts (Credit AND Debit)
        if (KnownPaymentApps.isEmailApp(packageName)) {
            if (!settings.emailAlertsEnabled) {
                return NotificationEvaluationResult.IgnoredDisabled
            }
            val emailCandidates = buildList {
                // Check individual stacked email lines first (newest first, e.g. Gmail InboxStyle)
                for (line in rawLines.asReversed()) {
                    add(line)
                }
                val body = listOf(title, bigTitle, text, bigText, subText, summaryText, tickerText)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" ")
                    .trim()
                if (body.isNotBlank()) add(body)
            }

            var matchedEmail: Pair<PaymentParser.EmailParseResult, String>? = null
            for (candidate in emailCandidates) {
                val parsedEmail = PaymentParser.parseBankEmail(candidate, fallbackTitle)
                if (parsedEmail != null) {
                    if (parsedEmail.isDebit && !settings.debitEmailAlertsEnabled) continue
                    // Deduplicate stacked InboxStyle lines cleanly
                    if (rawLines.contains(candidate)) {
                        val lineKey = "${packageName}_${sbn.id}_${sbn.tag}_${candidate}"
                        if (!isUnseenInboxLineAndRecord(lineKey, nowMs)) continue
                    }
                    matchedEmail = parsedEmail to candidate
                    break
                }
            }

            if (matchedEmail == null) {
                return if (isGroupSummary) NotificationEvaluationResult.IgnoredFlags else NotificationEvaluationResult.IgnoredNotCreditPayment
            }

            val (emailResult, emailRawText) = matchedEmail
            val eventWhen = notification.`when`.takeIf { it > 0L } ?: sbn.postTime
            val typeTag = if (emailResult.isDebit) "DR" else "CR"
            val notifSignature = "${packageName}_${typeTag}_${sbn.id}_${sbn.tag}_${eventWhen}_${emailResult.amount}_${emailResult.merchantOrPayer ?: ""}_${emailResult.refId ?: ""}"
            if (checkAndRecordL1Signature(notifSignature, nowMs)) {
                return NotificationEvaluationResult.SkippedL1Duplicate
            }

            val groupEchoKey = "${packageName}_${typeTag}_${emailResult.amount}_${emailResult.merchantOrPayer ?: ""}_${emailResult.refId ?: ""}"
            if (checkGroupSummaryEcho(groupEchoKey, isGroupSummary, nowMs)) {
                return NotificationEvaluationResult.SkippedL1Duplicate
            }

            val mailAppName = KnownPaymentApps.packageNames[packageName] ?: "Email"
            val sourceLabel = if (!emailResult.bankName.isNullOrBlank()) {
                "${emailResult.bankName} ($mailAppName)"
            } else {
                mailAppName
            }

            return NotificationEvaluationResult.Accepted(
                PaymentEvent(
                    amount = emailResult.amount,
                    sourceType = SourceType.NOTIFICATION,
                    sourceApp = packageName,
                    sourceAppName = sourceLabel,
                    payerName = emailResult.merchantOrPayer,
                    refId = emailResult.refId,
                    rawText = emailRawText,
                    isDebit = emailResult.isDebit
                )
            )
        }

        val messagesRaw = extras.get("android.messages")
        val messageBundles = mutableListOf<Bundle>()
        if (messagesRaw is Array<*>) {
            for (item in messagesRaw) {
                if (item is Bundle) messageBundles.add(item)
            }
        } else if (messagesRaw is List<*>) {
            for (item in messagesRaw) {
                if (item is Bundle) messageBundles.add(item)
            }
        }

        val (result, candidateFullText) = if (messageBundles.isNotEmpty()) {
            val latestBundle = messageBundles.last()
            val latestMsgText = latestBundle.getCharSequence("text")?.toString()?.trim() ?: ""
            val latestMsgSender = extractPersonName(latestBundle)
            val msgFallbackTitle = latestMsgSender ?: fallbackTitle

            val candidate = if (!msgFallbackTitle.isNullOrBlank() && !latestMsgText.contains(msgFallbackTitle, ignoreCase = true)) {
                "$msgFallbackTitle $latestMsgText"
            } else {
                latestMsgText
            }

            var effectiveCandidate = candidate
            var parseRes = PaymentParser.parse(
                text = candidate,
                fallbackTitle = msgFallbackTitle,
                packageName = packageName
            )

            if (parseRes.amount == null || !parseRes.isCredit) {
                val candidateWithContext = listOf(title, bigTitle, latestMsgSender ?: "", latestMsgText, text)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" ")
                val contextRes = PaymentParser.parse(
                    text = candidateWithContext,
                    fallbackTitle = msgFallbackTitle,
                    packageName = packageName
                )
                if (contextRes.amount != null && contextRes.isCredit) {
                    parseRes = contextRes
                    effectiveCandidate = candidateWithContext
                }
            }

            Pair(parseRes, effectiveCandidate)
        } else {
            // Stage A: Primary headline + body isolated from promo/settlement noise in subText/summaryText/infoText
            val primaryParts = listOf(title, bigTitle, conversationTitle, text, bigText)
                .filter { it.isNotBlank() }
                .distinct()
            val primaryText = primaryParts.joinToString(" ").trim()
            val primaryParse = if (primaryText.isNotBlank() && KnownPaymentApps.shouldProcessNotification(packageName, primaryText)) {
                PaymentParser.parse(
                    text = primaryText,
                    fallbackTitle = fallbackTitle,
                    packageName = packageName
                )
            } else {
                null
            }

            if (primaryParse != null && primaryParse.amount != null && primaryParse.isCredit) {
                Pair(primaryParse, primaryText)
            } else if (primaryText.isNotBlank() && PaymentParser.isExplicitNonCredit(primaryText)) {
                Pair(com.example.domain.model.ParseResult(amount = null, isCredit = false, rawText = primaryText), primaryText)
            } else {
                // Stage B: Scan InboxStyle EXTRA_TEXT_LINES individually (newest/unseen lines first)
                var lineMatch: Pair<com.example.domain.model.ParseResult, String>? = null
                if (rawLines.isNotEmpty()) {
                    for (line in rawLines.asReversed()) {
                        val lineCandidate = if (!fallbackTitle.isNullOrBlank() && !line.contains(fallbackTitle, ignoreCase = true)) {
                            "$fallbackTitle $line"
                        } else {
                            line
                        }
                        if (!KnownPaymentApps.shouldProcessNotification(packageName, lineCandidate)) continue
                        val parsedLine = PaymentParser.parse(
                            text = lineCandidate,
                            fallbackTitle = fallbackTitle,
                            packageName = packageName
                        )
                        if (parsedLine.amount != null && parsedLine.isCredit) {
                            val lineKey = "${packageName}_${sbn.id}_${sbn.tag}_${line}"
                            if (isUnseenInboxLineAndRecord(lineKey, nowMs)) {
                                lineMatch = Pair(parsedLine, lineCandidate)
                                break
                            }
                        }
                    }
                }

                if (lineMatch != null) {
                    lineMatch
                } else {
                    // Stage C: Full metadata fallback (e.g. OEM puts info in tickerText/subText)
                    val joinedLines = rawLines.joinToString(" ")
                    val allParts = listOf(
                        title, bigTitle, conversationTitle,
                        text, bigText, subText, summaryText, infoText, tickerText, joinedLines
                    ).filter { it.isNotBlank() }

                    val fullText = allParts.distinct().joinToString(" ").trim()
                    val parseRes = PaymentParser.parse(
                        text = fullText,
                        fallbackTitle = fallbackTitle,
                        packageName = packageName
                    )
                    Pair(parseRes, fullText)
                }
            }
        }

        if (!KnownPaymentApps.shouldProcessNotification(packageName, candidateFullText)) {
            return if (isGroupSummary) NotificationEvaluationResult.IgnoredFlags else NotificationEvaluationResult.IgnoredAppFilter
        }

        if (result.amount == null || !result.isCredit) {
            return if (isGroupSummary) NotificationEvaluationResult.IgnoredFlags else NotificationEvaluationResult.IgnoredNotCreditPayment
        }

        val eventWhen = notification.`when`.takeIf { it > 0L } ?: sbn.postTime
        val notifSignature = "${packageName}_${sbn.id}_${sbn.tag}_${eventWhen}_${result.amount}_${result.payerName ?: ""}_${result.refId ?: ""}"
        if (checkAndRecordL1Signature(notifSignature, nowMs)) {
            return NotificationEvaluationResult.SkippedL1Duplicate
        }

        val groupEchoKey = "${packageName}_${result.amount}_${result.payerName ?: ""}_${result.refId ?: ""}"
        if (checkGroupSummaryEcho(groupEchoKey, isGroupSummary, nowMs)) {
            return NotificationEvaluationResult.SkippedL1Duplicate
        }

        val appName = KnownPaymentApps.packageNames[packageName] ?: run {
            try {
                val appInfo = packageManager.getApplicationInfo(packageName, 0)
                packageManager.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                val pkgLower = packageName.lowercase()
                when {
                    pkgLower.contains("phonepe") -> "PhonePe"
                    pkgLower.contains("paytm") -> "Paytm"
                    pkgLower.contains("bharatpe") -> "BharatPe"
                    pkgLower.contains("bhim") || pkgLower.contains("npci") -> "BHIM UPI"
                    pkgLower.contains("kotak") -> "Kotak Bank"
                    pkgLower.contains("sbi") -> "SBI Bank"
                    pkgLower.contains("hdfc") -> "HDFC Bank"
                    pkgLower.contains("icici") -> "ICICI Bank"
                    pkgLower.contains("axis") -> "Axis Bank"
                    pkgLower.contains("pnb") -> "PNB Bank"
                    pkgLower.contains("bank") -> "Bank App"
                    else -> packageName
                }
            }
        }

        return NotificationEvaluationResult.Accepted(
            PaymentEvent(
                amount = result.amount,
                sourceType = SourceType.NOTIFICATION,
                sourceApp = packageName,
                sourceAppName = appName,
                payerName = result.payerName,
                refId = result.refId,
                rawText = candidateFullText
            )
        )
    }
}


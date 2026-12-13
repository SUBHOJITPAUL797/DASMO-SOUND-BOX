package com.example

import android.app.Application
import android.app.Notification
import android.app.Person
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import com.example.di.AppModule
import com.example.domain.model.AppSettings
import com.example.domain.model.PaymentEvent
import com.example.domain.model.SourceType
import com.example.domain.parser.PaymentParser
import com.example.service.BootReceiver
import com.example.service.NotificationEvaluationResult
import com.example.service.PaymentNotificationListener
import com.example.service.PaymentPipelineOutcome
import com.example.service.SmsReceiver
import com.example.service.SoundBoxForegroundService
import com.example.service.WatchdogReceiver
import com.example.util.AppLockManager
import com.example.util.KnownPaymentApps
import com.example.util.PermissionHelper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PhonePeAndNotificationReliabilityTest {

    private lateinit var context: Context
    private lateinit var listenerService: PaymentNotificationListener

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Application>()
        PaymentNotificationListener.clearSignatureCacheForTesting()
        listenerService = Robolectric.setupService(PaymentNotificationListener::class.java)
    }

    @After
    fun tearDown() {
        PaymentNotificationListener.clearSignatureCacheForTesting()
    }

    private fun makeSbn(
        packageName: String,
        id: Int = 1001,
        flags: Int = 0,
        whenMs: Long = 100_000L,
        postTimeMs: Long = whenMs,
        extrasBlock: Bundle.() -> Unit
    ): StatusBarNotification {
        val extras = Bundle().apply(extrasBlock)
        val notification = Notification().apply {
            this.extras = extras
            this.flags = flags
            this.`when` = whenMs
        }
        return StatusBarNotification(
            packageName,
            packageName,
            id,
            "tag",
            10001,
            1001,
            0,
            notification,
            Process.myUserHandle(),
            postTimeMs
        )
    }

    @Test
    fun `PhonePe and PhonePe Business packages are recognized across all variants`() {
        val phonePePackages = listOf(
            "com.phonepe.app",
            "com.phonepe.merchant.app",
            "com.phonepe.app.business",
            "com.phonepe.business",
            "com.phonepe.merchant",
            "com.phonepe.app.merchant"
        )
        for (pkg in phonePePackages) {
            assertTrue(
                "Package $pkg must be trusted in KnownPaymentApps",
                KnownPaymentApps.shouldProcessNotification(pkg, "₹150")
            )
        }
    }

    @Test
    fun `PhonePe Business settlement pending wording still announces received payment while true pending payment rejects`() {
        val settlementSamples = listOf(
            "Received ₹500 from Rahul Sharma. Settlement pending",
            "Payment received: ₹250.00 from Priya Singh. Settlement initiated to bank",
            "You've got ₹150 from Amit Kumar via PhonePe QR. Settlement is processing"
        )
        for (msg in settlementSamples) {
            val res = PaymentParser.parse(msg, fallbackTitle = "PhonePe Business", packageName = "com.phonepe.business")
            assertTrue("Expected received payment to succeed despite settlement wording: $msg", res.isCredit)
            assertTrue((res.amount ?: 0.0) > 0.0)
        }

        val truePendingSamples = listOf(
            "Payment of ₹3500 is pending confirmation",
            "Transaction pending for ₹500 to Zomato",
            "Payment initiated for ₹500. Waiting for bank confirmation"
        )
        for (msg in truePendingSamples) {
            val res = PaymentParser.parse(msg, fallbackTitle = "PhonePe", packageName = "com.phonepe.app")
            assertFalse("True pending transaction must be rejected: $msg", res.isCredit)
            assertNull(res.amount)
        }
    }

    @Test
    fun `PhonePe new templates Hindi symbolless and paid-at-store work cleanly and outgoing debits stay blocked`() {
        val validCases = listOf(
            Triple("com.phonepe.app", "Payment Successful: ₹500 from Sneha Verma", 500.0),
            Triple("com.phonepe.merchant.app", "Rahul Sharma paid at your store ₹120", 120.0),
            Triple("com.phonepe.app", "₹500 paid on your PhonePe QR", 500.0),
            Triple("com.phonepe.app", "₹750 transferred into your bank account", 750.0),
            Triple("com.phonepe.app", "रोहित से ₹500 प्राप्त", 500.0),
            Triple("com.phonepe.app", "Received 450 from Vikas Sharma", 450.0),
            Triple("com.phonepe.app", "You've got ₹199 from Neha", 199.0)
        )
        for ((pkg, msg, expectedAmount) in validCases) {
            val res = PaymentParser.parse(msg, packageName = pkg)
            assertTrue("Expected credit for $msg", res.isCredit)
            assertEquals("Wrong amount for $msg", expectedAmount, res.amount ?: 0.0, 0.01)
        }

        val named = PaymentParser.parse("PhonePe Rahul Sharma sent you ₹500", packageName = "com.phonepe.app")
        assertTrue(named.isCredit)
        assertEquals(500.0, named.amount!!, 0.01)
        assertEquals("Rahul Sharma", named.payerName)

        val outgoingCases = listOf(
            "Paid ₹500 to Zomato",
            "Paid at Starbucks ₹350 via PhonePe",
            "Sent ₹200 to Rahul Kumar"
        )
        for (msg in outgoingCases) {
            val res = PaymentParser.parse(msg, packageName = "com.phonepe.app")
            assertFalse("Outgoing payment must never announce as received credit: $msg", res.isCredit)
            assertNull(res.amount)
        }
    }

    @Test
    fun `Notification listener isolates promo subText so valid PhonePe payment is not poisoned`() {
        val sbn = makeSbn(packageName = "com.phonepe.app", id = 11, whenMs = 10_000L) {
            putString(Notification.EXTRA_TITLE, "Money Received")
            putString(Notification.EXTRA_TEXT, "Received ₹500 from Rahul Kumar")
            putString(Notification.EXTRA_SUB_TEXT, "Win up to ₹100 cashback offer on next payment!")
        }

        val eval = listenerService.evaluateStatusBarNotification(sbn, "com.phonepe.app", AppSettings(), nowMs = 10_000L)
        assertTrue("Expected promo subText not to poison primary payment, got $eval", eval is NotificationEvaluationResult.Accepted)
        val accepted = eval as NotificationEvaluationResult.Accepted
        assertEquals(500.0, accepted.event.amount, 0.01)
        assertEquals("Rahul Kumar", accepted.event.payerName)
    }

    @Test
    fun `Notification listener extracts payer from Android MessagingStyle sender_person`() {
        val person = Person.Builder().setName("Anita Desai").build()
        val msgBundle = Bundle().apply {
            putCharSequence("text", "₹320 received")
            putParcelable("sender_person", person)
            putLong("time", 20_000L)
        }
        val sbn = makeSbn(packageName = "com.google.android.apps.nbu.paisa.user", id = 22, whenMs = 20_000L) {
            putString(Notification.EXTRA_TITLE, "Google Pay")
            putString(Notification.EXTRA_TEXT, "₹320 received")
            putParcelableArray("android.messages", arrayOf<Parcelable>(msgBundle))
        }

        val eval = listenerService.evaluateStatusBarNotification(
            sbn,
            "com.google.android.apps.nbu.paisa.user",
            AppSettings(),
            nowMs = 20_000L
        )
        assertTrue("Expected MessagingStyle sender_person notification to be Accepted, got $eval", eval is NotificationEvaluationResult.Accepted)
        val accepted = eval as NotificationEvaluationResult.Accepted
        assertEquals(320.0, accepted.event.amount, 0.01)
        assertEquals("Anita Desai", accepted.event.payerName)
    }

    @Test
    fun `Notification listener accepts solo FLAG_GROUP_SUMMARY payment and suppresses duplicate summary echo after child`() {
        val settings = AppSettings()

        // Case 1: Solo FLAG_GROUP_SUMMARY notification with actual PhonePe credit (child never delivered)
        val soloSummary = makeSbn(
            packageName = "com.phonepe.business",
            id = 0,
            flags = Notification.FLAG_GROUP_SUMMARY,
            whenMs = 30_000L
        ) {
            putString(Notification.EXTRA_TITLE, "PhonePe Business")
            putString(Notification.EXTRA_TEXT, "Received ₹450 from Karan Malhotra")
        }
        val soloEval = listenerService.evaluateStatusBarNotification(soloSummary, "com.phonepe.business", settings, nowMs = 30_000L)
        assertTrue("Solo group summary carrying valid payment must be accepted, got $soloEval", soloEval is NotificationEvaluationResult.Accepted)

        // Case 2: Child arrives first, followed 200ms later by summary echoing the same payment -> only child accepted
        PaymentNotificationListener.clearSignatureCacheForTesting()
        val childSbn = makeSbn(packageName = "com.phonepe.app", id = 101, flags = 0, whenMs = 50_000L) {
            putString(Notification.EXTRA_TITLE, "PhonePe")
            putString(Notification.EXTRA_TEXT, "Received ₹600 from Deepa Joshi")
        }
        val summaryEcho = makeSbn(packageName = "com.phonepe.app", id = 0, flags = Notification.FLAG_GROUP_SUMMARY, whenMs = 50_200L) {
            putString(Notification.EXTRA_TITLE, "PhonePe")
            putString(Notification.EXTRA_TEXT, "Received ₹600 from Deepa Joshi")
        }

        val childRes = listenerService.evaluateStatusBarNotification(childSbn, "com.phonepe.app", settings, nowMs = 50_000L)
        val summaryRes = listenerService.evaluateStatusBarNotification(summaryEcho, "com.phonepe.app", settings, nowMs = 50_200L)
        assertTrue(childRes is NotificationEvaluationResult.Accepted)
        assertEquals(NotificationEvaluationResult.SkippedL1Duplicate, summaryRes)
    }

    @Test
    fun `Notification listener allows back to back PhonePe notifications that reuse the same sbn id at different timestamps`() {
        val settings = AppSettings()
        val first = makeSbn(packageName = "com.phonepe.app", id = 0, whenMs = 100_000L) {
            putString(Notification.EXTRA_TITLE, "PhonePe")
            putString(Notification.EXTRA_TEXT, "Received ₹10")
        }
        val second = makeSbn(packageName = "com.phonepe.app", id = 0, whenMs = 108_000L) {
            putString(Notification.EXTRA_TITLE, "PhonePe")
            putString(Notification.EXTRA_TEXT, "Received ₹10")
        }

        val r1 = listenerService.evaluateStatusBarNotification(first, "com.phonepe.app", settings, nowMs = 100_000L)
        val r2 = listenerService.evaluateStatusBarNotification(second, "com.phonepe.app", settings, nowMs = 108_000L)
        assertTrue("First ₹10 payment must be Accepted, got $r1", r1 is NotificationEvaluationResult.Accepted)
        assertTrue("Second ₹10 payment 8s later with reused id=0 must pass L1, got $r2", r2 is NotificationEvaluationResult.Accepted)
    }

    @Test
    fun `Notification listener scans InboxStyle EXTRA_TEXT_LINES individually`() {
        val sbn = makeSbn(packageName = "com.phonepe.business", id = 77, whenMs = 200_000L) {
            putString(Notification.EXTRA_TITLE, "PhonePe Business")
            putString(Notification.EXTRA_TEXT, "2 new payments received")
            putCharSequenceArray(
                Notification.EXTRA_TEXT_LINES,
                arrayOf("Received ₹100 from Mohan", "Received ₹850 from Suresh Patel")
            )
        }

        val eval = listenerService.evaluateStatusBarNotification(sbn, "com.phonepe.business", AppSettings(), nowMs = 200_000L)
        assertTrue("Expected InboxStyle lines to match latest payment, got $eval", eval is NotificationEvaluationResult.Accepted)
        val accepted = eval as NotificationEvaluationResult.Accepted
        assertEquals(850.0, accepted.event.amount, 0.01)
        assertEquals("Suresh Patel", accepted.event.payerName)
    }

    @Test
    fun `SmsReceiver accepts modern TRAI DLT -S and -T headers while rejecting -P promo headers`() {
        assertTrue(SmsReceiver.isEligibleBankSender("AX-HDFCBK-S"))
        assertTrue(SmsReceiver.isEligibleBankSender("VM-UJJIVN-S"))
        assertTrue(SmsReceiver.isEligibleBankSender("JD-CITIIN-T"))
        assertTrue(SmsReceiver.isEligibleBankSender("AD-SBIINB-G"))

        assertFalse(SmsReceiver.isEligibleBankSender("AX-HDFCBK-P"))
        assertFalse(SmsReceiver.isEligibleBankSender("VM-LOANOF-P"))
        assertFalse(SmsReceiver.isEligibleBankSender(""))
    }

    @Test
    fun `Direct fallback processPaymentEvent handles announcement, dedup, and threshold safely`() = runBlocking {
        AppModule.getOrInit(context)
        AppModule.settingsRepository?.updateSettings {
            it.copy(
                isEnabled = true,
                chimeEnabled = false,
                flashAlertEnabled = false,
                minAmountThreshold = 50.0,
                dedupWindowSeconds = 60
            )
        }

        val uniqueSuffix = System.nanoTime()
        val below = PaymentEvent(
            amount = 20.0,
            sourceType = SourceType.NOTIFICATION,
            sourceApp = "com.phonepe.app",
            sourceAppName = "PhonePe",
            payerName = "Small Payer",
            refId = "UTR_BELOW_$uniqueSuffix",
            rawText = "Received ₹20 from Small Payer"
        )
        assertEquals(PaymentPipelineOutcome.BelowThreshold, SoundBoxForegroundService.processPaymentEvent(context, below))

        val valid = PaymentEvent(
            amount = 550.0,
            sourceType = SourceType.NOTIFICATION,
            sourceApp = "com.phonepe.app",
            sourceAppName = "PhonePe",
            payerName = "Ramesh Kumar",
            refId = "UTR_VALID_$uniqueSuffix",
            rawText = "Received ₹550 from Ramesh Kumar"
        )
        val firstOutcome = SoundBoxForegroundService.processPaymentEvent(context, valid)
        assertTrue("Expected Announced outcome, got $firstOutcome", firstOutcome is PaymentPipelineOutcome.Announced)

        val dupOutcome = SoundBoxForegroundService.processPaymentEvent(context, valid)
        assertEquals(PaymentPipelineOutcome.DuplicateSkipped, dupOutcome)
    }

    @Test
    fun `BootReceiver schedules watchdog safely and PermissionHelper reflects runtime grant state`() {
        BootReceiver.scheduleWatchdog(context)
        val app = context as Application
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val shadowAlarm = org.robolectric.Shadows.shadowOf(alarmManager)
        assertTrue("Expected watchdog alarm to be scheduled", shadowAlarm.scheduledAlarms.isNotEmpty())

        assertFalse(PermissionHelper.hasSmsPermission(context))
        assertFalse(PermissionHelper.hasPostNotificationsPermission(context))

        org.robolectric.Shadows.shadowOf(app).grantPermissions(
            android.Manifest.permission.RECEIVE_SMS,
            android.Manifest.permission.POST_NOTIFICATIONS
        )
        assertTrue(PermissionHelper.hasSmsPermission(context))
        assertTrue(PermissionHelper.hasPostNotificationsPermission(context))
    }

    @Test
    fun `WatchdogReceiver does not restart service when SoundBox and AppLock are both disabled`() = runBlocking {
        AppModule.getOrInit(context)
        AppModule.settingsRepository?.updateSettings {
            it.copy(isEnabled = false, appLockEnabled = false)
        }
        val app = context as Application
        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        shadowApp.clearStartedServices()

        WatchdogReceiver().onReceive(
            context,
            android.content.Intent("com.soundboxpro.WATCHDOG_CHECK")
        )
        assertNull(
            "WatchdogReceiver must not start service when user paused both SoundBox and AppLock",
            shadowApp.peekNextStartedService()
        )
        AppLockManager.relockAll()
    }

    @Test
    fun `Bank debit deduct DR and beneficiary-credited SMS messages are never misclassified as received`() {
        val debitSmsSamples = listOf(
            // Debit SMS that also mentions beneficiary "credited"
            "Your A/c no. XX1234 is debited for Rs.500.00 on 12-12-26 and a/c no. XX5678 credited",
            "ICICI Bank Acct XX123 debited for Rs 500.00 on 12-Dec-26; RAHUL credited.",
            "A/c XX1234 debited by Rs 500.00 and VPA rahul@okaxis credited. Ref 123456789012",
            // Bank deduct / deduction wording
            "Rs 500.00 deducted from A/c XX1234 towards UPI txn. Avl Bal Rs 12,000.00 Cr",
            "INR 500.00 deduct from your A/c XX1234 on 12-12-26",
            "Deduction of Rs 299.00 from your account XX1234 for subscription",
            // HDFC / Kotak outgoing transfer SMS without word "debited"
            "Sent Rs.500.00 From HDFC Bank A/C *1234 To RAHUL SHARMA On 12/12/26 Ref 123456789012",
            "Sent Rs.500 from Kotak Bank AC X1234 to rahul@okaxis via UPI",
            "Amt Sent Rs.450.00 from your A/c XX1234 to Priya",
            // SBI / Axis / BOB / DR formats
            "Dear UPI user A/C X1234 debited by 500.0 trf to RAHUL Refno 123456789012",
            "A/c XX1234 DR Rs 500.00 on 12-12-26 to RAHUL",
            "Rs.500.00 DR from A/c XX1234",
            "UPI/DR/412345678901/Rahul Rs 500.00",
            // Auto-debit, card spend, ATM withdrawal, balance-only Cr alert
            "Auto-debit of Rs 500.00 from A/c XX1234 for Mutual Fund SIP",
            "Available Balance in A/c XX1234 is Rs 5,000.00 Cr",
            "Withdrawn Rs 2000 from ATM at MG Road via Card XX1234",
            "Spent Rs 1,200 on Debit Card XX1234 at Amazon",
            "Debit Card Txn of Rs 500 at Amazon",
            "Thank you for spending Rs. 750.00 on your HDFC Bank Card XX1234",
            // Hindi deduct alerts
            "आपके खाते से ₹500 काटे गए हैं",
            "आपके खाते से ₹500 डेबिट हुए",
            "राहुल को ₹500 भुगतान किया"
        )

        for (sms in debitSmsSamples) {
            val res = PaymentParser.parse(sms, packageName = "com.android.messaging")
            assertFalse("Debit/balance SMS must NEVER be treated as received credit: $sms", res.isCredit)
            assertNull("Amount must be null for debit/balance SMS: $sms", res.amount)
        }
    }

    @Test
    fun `Outgoing PhonePe GPay Paytm notifications with prepended title or without recipient stay blocked`() {
        val outgoingNotifications = listOf(
            "com.phonepe.app" to "PhonePe Paid ₹500 to Rahul",
            "com.phonepe.app" to "PhonePe Paid ₹500 for Jio Recharge",
            "com.phonepe.app" to "Paid via PhonePe ₹500",
            "com.google.android.apps.nbu.paisa.user" to "Google Pay Sent ₹250 to Priya",
            "net.one97.paytm" to "Paytm ₹500 paid to Swiggy",
            "in.org.npci.upiapp" to "BHIM Payment of Rs. 350.00 to Zomato successful"
        )

        for ((pkg, text) in outgoingNotifications) {
            val res = PaymentParser.parse(text, packageName = pkg)
            assertFalse("Outgoing UPI notification must never trigger credit: $text", res.isCredit)
            assertNull(res.amount)
        }
    }

    @Test
    fun `Notification listener does not fall back to historical InboxStyle credit line when primary headline is a debit`() {
        val sbn = makeSbn(packageName = "com.phonepe.app", id = 88, whenMs = 300_000L) {
            putString(Notification.EXTRA_TITLE, "PhonePe")
            putString(Notification.EXTRA_TEXT, "Paid ₹500 to Rahul Sharma")
            putCharSequenceArray(
                Notification.EXTRA_TEXT_LINES,
                arrayOf("Received ₹100 from Mohan", "Paid ₹500 to Rahul Sharma")
            )
        }

        val eval = listenerService.evaluateStatusBarNotification(sbn, "com.phonepe.app", AppSettings(), nowMs = 300_000L)
        assertEquals(NotificationEvaluationResult.IgnoredNotCreditPayment, eval)
    }
}

package com.example

import com.example.data.database.DedupDao
import com.example.data.database.entity.DedupEntity
import com.example.domain.model.AppSettings
import com.example.domain.parser.PaymentParser
import com.example.domain.repository.SettingsRepository
import com.example.util.ChimePlayer
import com.example.util.DedupEngine
import com.example.util.KnownPaymentApps
import com.example.util.UpiQrParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailPaymentAndInstantSpeechTest {

    @Test
    fun `known email apps are registered properly`() {
        assertTrue(KnownPaymentApps.isEmailApp("com.google.android.gm"))
        assertTrue(KnownPaymentApps.isEmailApp("com.microsoft.office.outlook"))
        assertTrue(KnownPaymentApps.isEmailApp("com.yahoo.mobile.client.android.mail"))
        assertTrue(KnownPaymentApps.isEmailApp("com.samsung.android.email.provider"))
        assertFalse(KnownPaymentApps.isEmailApp("com.phonepe.app"))
    }

    @Test
    fun `bank credit email parses correctly`() {
        val email = "HDFC Bank: Rs. 2,500.00 has been credited to your A/c XX4321 from Rahul Kumar. UPI Ref 123456789012."
        val res = PaymentParser.parseBankEmail(email, "HDFC Bank Alert")
        assertNotNull(res)
        assertEquals(2500.0, res!!.amount, 0.01)
        assertFalse(res.isDebit)
        assertEquals("HDFC Bank", res.bankName)
        assertEquals("123456789012", res.refId)
    }

    @Test
    fun `bank debit email parses correctly as debit`() {
        val email = "ICICI Bank Alert: INR 1,249.50 debited from your Account XX8821 towards Amazon India on 26-Dec-26. Ref No 987654321012."
        val res = PaymentParser.parseBankEmail(email, "Transaction alert")
        assertNotNull(res)
        assertEquals(1249.50, res!!.amount, 0.01)
        assertTrue(res.isDebit)
        assertEquals("ICICI Bank", res.bankName)
        assertEquals("987654321012", res.refId)
    }

    @Test
    fun `bank deducted email parses cleanly`() {
        val email = "SBI: Rs 500 deducted from A/c XX1009 at Swiggy."
        val res = PaymentParser.parseBankEmail(email, "SBI Debit Alert")
        assertNotNull(res)
        assertEquals(500.0, res!!.amount, 0.01)
        assertTrue(res.isDebit)
    }

    @Test
    fun `otp promo loan and non-bank emails are strictly rejected`() {
        assertNull(PaymentParser.parseBankEmail("Your HDFC Bank OTP for Rs 5000 transaction is 482910.", "OTP"))
        assertNull(PaymentParser.parseBankEmail("Congratulations! Pre-approved personal loan of Rs 5,00,000 from ICICI Bank", "Offer"))
        assertNull(PaymentParser.parseBankEmail("Flat 50% off voucher! Save Rs 1000 today. Unsubscribe anytime.", "Deals"))
        assertNull(PaymentParser.parseBankEmail("Your monthly newsletter is here with ₹100 tips.", "Newsletter"))
        assertNull(PaymentParser.parseBankEmail("Payment failed for Rs 450 at Uber from your HDFC Bank account.", "Alert"))
    }

    @Test
    fun `existing sms parser still strictly rejects debit alerts`() {
        val smsDebit = "Rs. 500 debited from your A/c XX1234 on 26-Dec-26."
        val parsed = PaymentParser.parse(smsDebit, null, "com.google.android.apps.messaging")
        assertNull(parsed.amount)
        assertFalse(parsed.isCredit)
    }

    @Test
    fun `chime overlap is strictly shorter than full chime duration for instant speech`() {
        listOf("PAYTM_DING_DONG", "CASH_BELL", "SYNTH_UPBEAT", "SYSTEM_DEFAULT").forEach { style ->
            val duration = ChimePlayer.getChimeDurationMs(style)
            val overlap = ChimePlayer.getChimeOverlapMs(style)
            assertTrue("Overlap should be > 0 for $style", overlap > 0L)
            assertTrue("Overlap ($overlap) must be < full duration ($duration) for $style", overlap < duration)
        }
        assertEquals(0L, ChimePlayer.getChimeOverlapMs("MUTE"))
    }

    @Test
    fun `upi qr parser decodes upi links and plain text`() {
        val upi = UpiQrParser.parse("upi://pay?pa=sharma@okaxis&pn=Sharma%20Sweets&am=250.00&cu=INR")
        assertTrue(upi.isUpi)
        assertEquals("sharma@okaxis", upi.upiId)
        assertEquals("Sharma Sweets", upi.payeeName)
        assertEquals("250.00", upi.amount)

        val plain = UpiQrParser.parse("https://dasmo.in")
        assertFalse(plain.isUpi)
        assertEquals("https://dasmo.in", plain.rawValue)
    }

    @Test
    fun `credit and debit events of same amount do not collide in dedup engine`() = runBlocking {
        val records = mutableListOf<DedupEntity>()
        val fakeDao = object : DedupDao {
            override suspend fun getValidRecord(key: String, now: Long): DedupEntity? {
                return records.firstOrNull { it.dedupKey == key && it.expiresAt > now }
            }
            override suspend fun insertRecord(record: DedupEntity) {
                records.add(record)
            }
            override suspend fun getValidRecordsByAmount(amount: Double, now: Long): List<DedupEntity> {
                return records.filter { it.amount == amount && it.expiresAt > now }
            }
            override suspend fun cleanupExpiredRecords(now: Long) {
                records.removeAll { it.expiresAt < now }
            }
        }
        val state = MutableStateFlow(AppSettings(dedupWindowSeconds = 60))
        val fakeRepo = object : SettingsRepository {
            override fun getSettings(): Flow<AppSettings> = state
            override fun getLatestSettings(): AppSettings = state.value
            override suspend fun updateSettings(transform: suspend (AppSettings) -> AppSettings) {
                state.value = transform(state.value)
            }
            override suspend fun updateIsEnabled(enabled: Boolean) {}
            override suspend fun updateHasCompletedOnboarding(completed: Boolean) {}
            override suspend fun updateAppLockEnabled(enabled: Boolean) {}
            override suspend fun updateAppLockType(type: String) {}
            override suspend fun updateAppLockPin(pin: String) {}
            override suspend fun updateAppLockPattern(pattern: String) {}
            override suspend fun updateAppLockPassword(password: String) {}
            override suspend fun updateLockedAppPackages(packages: Set<String>) {}
            override suspend fun updateIntruderSelfieEnabled(enabled: Boolean) {}
        }

        val engine = DedupEngine(fakeDao, fakeRepo)
        assertFalse(engine.isDuplicate(500.0, "HDFC Bank", "111222333444", isDebit = false))
        // Same amount within same window, opposite direction -> MUST NOT be skipped!
        assertFalse(engine.isDuplicate(500.0, "HDFC Bank", "555666777888", isDebit = true))
        // Same amount & same direction & same refId -> MUST be skipped!
        assertTrue(engine.isDuplicate(500.0, "HDFC Bank", "555666777888", isDebit = true))
    }
}

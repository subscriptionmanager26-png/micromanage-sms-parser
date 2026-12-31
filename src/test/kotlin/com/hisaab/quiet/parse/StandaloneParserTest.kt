package com.hisaab.quiet.parse

import com.hisaab.quiet.sms.DltPrincipalEntities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The parser runs on a plain JVM, without Android. Every SMS here is made up. */
class StandaloneParserTest {
    @Test
    fun readsAUpiDebitWithoutAndroid() {
        val body = "Your A/c XX7305 is debited for Rs.640.00 on 04-06-25 towards UPI/meera.n@okicici. Avl Bal Rs.12,015.75"
        assertEquals(SmsKind.FINANCIAL, SmsClassifier.classify("VM-HDFCBK", body))
        val p = BuiltInParsers.parse(SmsMessage(id = 1, sender = "VM-HDFCBK", body = body, timestamp = 1_749_000_000_000L))
        assertNotNull(p)
        assertEquals(Direction.DEBIT, p!!.direction)
        assertEquals(64_000L, p.amountPaise)
        assertEquals("7305", p.last4)
    }

    @Test
    fun findsAnOtp() {
        assertEquals("591034", OtpExtractor.extractCode("591034 is your OTP to sign in to Quillpay. Do not share it."))
    }

    @Test
    fun loadsTheSenderTableFromAnySource() {
        DltPrincipalEntities.setForTests(emptyMap())
        DltPrincipalEntities.ensureLoaded { mapOf("qzbank" to " QUARTZ BANK LIMITED ", "EMPTY" to "") }
        assertTrue(DltPrincipalEntities.isLoaded)
        assertEquals("QUARTZ BANK LIMITED", DltPrincipalEntities.principalName("QZBANK"))
        assertEquals(null, DltPrincipalEntities.principalName("EMPTY"))
        DltPrincipalEntities.setForTests(emptyMap())
    }
}

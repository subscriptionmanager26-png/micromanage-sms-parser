package com.hisaab.quiet.sms

import java.util.concurrent.TimeUnit

/** UI + notifications: OTPs older than this are not shown (typical SMS validity ≤10 min). */
object OtpPolicy {
    val ACTIVE_MS: Long = TimeUnit.MINUTES.toMillis(10)
    const val MAX_INBOX: Int = 3
}
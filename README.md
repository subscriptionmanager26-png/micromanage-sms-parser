# MicroManage SMS parser

The SMS parser behind [MicroManage](https://play.google.com/store/apps/details?id=com.micro.myapp), an Android app that
organises money from the messages on your phone.

It takes one SMS (sender, body, time) and tells you:

- whether it is about money at all, or a one-time code
- for bank, card, UPI, wallet, bill-due and mandate messages: the amount, debit or credit, the account or card's last
  four digits, the merchant or person, the balance and the reference number
- a readable name for the sender header (`VM-HDFCBK` → HDFC Bank)

It is plain Kotlin on the JVM: no Android, no network, no storage. Everything runs on the device, and nothing leaves it.

## Use

```kotlin
import com.hisaab.quiet.parse.*

val sms = SmsMessage(id = 1, sender = "VM-HDFCBK", body = text, timestamp = sentAtMs)
if (SmsClassifier.classify(sms.sender, sms.body) == SmsKind.FINANCIAL) {
    val reading = BuiltInParsers.parse(sms)
    // reading?.amountPaise, direction, last4, merchantRaw, counterpartyVpa, balancePaise, referenceId …
}

val code = OtpExtractor.extractCode(text) // "591034", or null
```

The optional sender-header table (`DltPrincipalEntities`) is supplied by you:
`DltPrincipalEntities.ensureLoaded { mapOf("HDFCBK" to "HDFC Bank Limited") }`.

## Build and test

```bash
./gradlew test
```

Needs JDK 17 or newer.

## Status

Version 0.1. The package is still `com.hisaab.quiet`, the app's original name. The public API may change before 1.0.
Formats are mostly Indian banks, cards, UPI apps and billers.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). The one rule that matters most: **every SMS in this repository is made up.**
Never paste a real message, OTP, account number, phone number, UPI ID or name.

## Licence

Apache License 2.0. See [LICENSE](LICENSE). Bank and company names appear only to label messages; they belong to their
owners.

package com.hisaab.quiet.parse

import com.hisaab.quiet.parse.SmsKind
import java.util.concurrent.ConcurrentHashMap

object Classifier {
    private const val SENDER_CACHE_MAX = 20_000
    private val normalizedSenderCache = ConcurrentHashMap<String, String>()
    private val senderKeyCache = ConcurrentHashMap<String, String>()

    private val DLT_SENDER = Regex("^[A-Z]{2}-[A-Z0-9]{3,8}(-[STGP])?$", RegexOption.IGNORE_CASE)
    private val PHONE_SENDER = Regex("^\\+?\\d{10,15}$")
    private val LEGACY_SENDER_HEADER = Regex("^([A-Z]{2})([A-Z0-9]{3,10})(-[STGP])?$")
    private val DLT_SENDER_KEY = Regex("^([A-Z]{2})-([A-Z0-9]{3,8})(-[STGP])?$")
    private val HUBLMN_FINANCIAL = Regex("(?i)\\b(deposit|withdrawal|received)\\b")
    private val AMOUNT = Regex("(?i)(?:rs\\.?|inr\\.?|₹)\\s*[\\d,]+(?:\\.\\d{1,2})?")
    private val BARE_AMOUNT_AFTER_VERB = Regex(
        "(?i)(?:debited|credited)\\s+(?:by|for|with)\\s+[\\d,]+(?:\\.\\d{1,2})?",
    )
    private val AMOUNT_BEFORE_INR = Regex("(?i)[\\d,]+(?:\\.\\d{1,2})?\\s+INR\\b")
    private val FX_AMOUNT = Regex(
        "(?i)\\b(?:usd|eur|gbp|aud|sgd)\\.?\\s*[\\d,]+(?:\\.\\d{1,2})?|" +
            "(?i)(?:txn\\s+amt:|amt:)\\s*(?:usd|eur|gbp|aud|sgd)\\.?[\\d,]+(?:\\.\\d{1,2})?",
    )

    /** Real OTP / verification messages only — not "without OTP/PIN" on spend alerts. */
    private val OTP_BODY = listOf(
        Regex("(?i)\\botp\\s+is\\b"),
        Regex("(?i)\\bis\\s+your\\s+otp\\b"),
        Regex("(?i)one[-\\s]?time\\s+password"),
        Regex("(?i)\\botp\\s+for\\b"),
        Regex("(?i)verification\\s+code"),
        Regex("(?i)\\botp\\s+\\d{4,8}\\b"),
        Regex("(?i)\\botp\\b[^\\n]{0,80}\\bdo\\s+not\\s+share\\b"),
        Regex("(?i)\\bdo\\s+not\\s+share\\b[^\\n]{0,80}\\botp\\b"),
        Regex("(?i)\\bis your otp for payment\\b"),
        Regex("(?i)\\botp\\s+to\\s+[^\\n]{1,160}?\\bis\\s+\\d{4,8}\\b"),
    )

    /** DLT header with a trailing type letter: "AD-SBYONO-S" (operator-principal-type). */
    private val DLT_WITH_TYPE = Regex("^[A-Z]{2}-([A-Z0-9]{6})-[STGP]$", RegexOption.IGNORE_CASE)
    /** Principal with only a type suffix: "SBYONO-S". */
    private val PRINCIPAL_WITH_TYPE = Regex("^([A-Z0-9]{5,6}|[0-9]{6})-[STGP]$", RegexOption.IGNORE_CASE)

    /** Old inbox headers concatenated (e.g. ADHDFCBK) → AD-HDFCBK for DLT checks. */
    private fun normalizeSenderHeader(sender: String): String {
        normalizedSenderCache[sender]?.let { return it }
        // Some phones show the type letter "S" as "$" ("AD-SBIINB-$").
        var upper = sender.trim().uppercase().replacePart(SmsRules.regex("\\$-"), "S-")
        if (upper.length == 8 && upper.contains('$')) upper = upper.replaceFirst("$", "S")
        val result = when {
            DLT_SENDER.matches(upper) -> upper
            DLT_WITH_TYPE.matches(upper) -> upper
            !upper.contains("-") && upper.length == 8 && upper.all { it.isLetter() } ->
                "${upper.take(2)}-${upper.drop(2)}"
            !upper.contains("-") && upper.length < 8 -> upper
            else -> {
                val legacy = LEGACY_SENDER_HEADER.findPart(upper)
                when {
                    legacy == null -> PRINCIPAL_WITH_TYPE.findPart(upper)?.groupValues?.get(1) ?: upper
                    legacy.groupValues[3].isNotEmpty() ->
                        "${legacy.groupValues[1]}-${legacy.groupValues[2]}${legacy.groupValues[3]}"
                    else -> "${legacy.groupValues[1]}-${legacy.groupValues[2]}"
                }
            }
        }
        if (normalizedSenderCache.size < SENDER_CACHE_MAX) {
            normalizedSenderCache.putIfAbsent(sender, result)
        }
        return result
    }

    private val PROMO_BODY = listOf(
        Regex("(?i)\\bpre-?approved\\b"),
        Regex("(?i)loan\\s*offer"),
        Regex("(?i)\\bpromo\\b"),
        Regex("(?i)cashback\\s+offer"),
        Regex("(?i)\\bexclusive\\s+offer\\b"),
        Regex("(?i)\\boffer\\b"),
        Regex("(?i)\\bcongratulations\\b"),
        Regex("(?i)\\beligible\\b"),
        Regex("(?i)last\\s+chance"),
        Regex("(?i)\\bhurry\\b"),
        Regex("(?i)annual\\s+fee\\s+waiver"),
        Regex("(?i)\\bmilestone\\b"),
        Regex("(?i)can\\s+be\\s+paid\\s+in\\s+parts"),
        Regex("(?i)convert\\s+txn"),
        Regex("(?i)\\bflexipay\\b"),
        Regex("(?i)credit\\s+limit\\s+increase"),
        Regex("(?i)increase(?:ing)?\\s+(?:the\\s+)?(?:credit\\s+)?limit"),
        Regex("(?i)raise\\s+the\\s+limit"),
        Regex("(?i)limit\\s+on\\b[^.\\n]{0,120}\\bfrom\\s+rs"),
        Regex("(?i)\\bcheck\\s+eligibility\\b"),
        Regex("(?i)\\bupgrade\\b"),
        Regex("(?i)gift\\s+card\\s+is\\s+now\\s+active"),
        Regex("(?i)payment[^.\\n]{0,80}was\\s+not\\s+completed"),
        Regex("(?i)will\\s+get\\s+refunded"),
        Regex("(?i)apply\\s+now"),
        Regex("(?i)thanks\\s+for\\s+applying"),
        Regex("(?i)loan\\s+request\\s+with"),
        Regex("(?i)loan\\s+request\\s+is\\s+received"),
        Regex("(?i)thank you for applying for a loan"),
        Regex("(?i)applying for a loan from"),
        Regex("(?i)flash deal-?get rs"),
        Regex("(?i)payzapp upi and get rs"),
        Regex("(?i)gift card .+ has been added to your"),
        Regex("(?i)otp to complete your .+ wallet txn"),
        Regex("(?i)recharge your jio no"),
        Regex("(?i)refer for a .+ credit card to earn"),
        Regex("(?i)pay rent on nobroker"),
        Regex("(?i)instant money transfer from credit card to account of your landlord"),
        Regex("(?i)get up to rs.*in just 30 mins"),
        Regex("(?i)1-click away from taking inr"),
        Regex("(?i)exclusive offer alert"),
        Regex("(?i)welcome bonus free"),
        Regex("(?i)\\bbonus\\s+points\\s+worth\\b"),
        // Shop coupons worded like money: "Rs.200 coupon credited in your A/C", "credited to your A/C. Apply code …".
        Regex("(?i)\\bcoupon\\b[^.\\n]{0,40}\\bcredited\\b|\\bcredited\\b[^.\\n]{0,30}\\bcoupon\\b"),
        Regex("(?i)\\bcredited\\s+(?:rs\\.?|inr|₹)\\s*[\\d,]+\\s+off\\b"),
        Regex("(?i)\\bcredited\\b[\\s\\S]{0,60}?\\b(?:apply|use)\\s+(?:the\\s+)?code\\b"),
        Regex("(?i)mobikwik bonus offer"),
        Regex("(?i)financial needs can come suddenly"),
        Regex("(?i)home delivery of \\d{4} .+ is confirm"),
        Regex("(?i)car is no longer available"),
        Regex("(?i)refund of rs.*has been initiated against your booking"),
        Regex("(?i)lic premium intimation"),
        Regex("(?i)electricity bill dated .+ for acid"),
        Regex("(?i)premium intimation : policy no"),
        Regex("(?i)nobroker pay rent bharo"),
        Regex("(?i)book a new home on nobroker at rs zero"),
        Regex("(?i)pay your rent via credit card on nobroker"),
        Regex("(?i)we made rent payment easy"),
        Regex("(?i)save upto rs.*use code"),
        Regex("(?i)get flat rs.*cashback"),
        Regex("(?i)say goodbye to hassle"),
        Regex("(?i)advance rental plan for your airtel"),
        Regex("(?i)convert your transaction of rs"),
        Regex("(?i)get instant funds up to rs"),
        Regex("(?i)add-on card\\.? app"),
        Regex("(?i)zomato voucher with every add-on"),
        Regex("(?i)your gift card no"),
        Regex("(?i)deposit due\\.\\s*an instalment"),
        Regex("(?i)subscription renewal with .+ is due on"),
        Regex("(?i)emi plans starting at"),
        Regex("(?i)pre qualified credit card"),
        Regex("(?i)amazon pay gift card on cumulative spends"),
        Regex("(?i)reduce your utility bill by flat"),
        Regex("(?i)check instant eligibility for upto rs"),
        Regex("(?i)festive treats"),
        Regex("(?i)dhani onefreedom card"),
        Regex("(?i)lifetime free credit card from rbl"),
        Regex("(?i)thank you for applying for sbi credit card"),
        Regex("(?i)book encash of rs"),
        Regex("(?i)recharge today on amazon.*jio no"),
        Regex("(?i)the car\\s+you were booking on cars"),
        Regex("(?i)live with rbi compliant e-mandate framework"),
        Regex("(?i)rs\\.?\\s*#?[\\d,]+\\s+voucher for you.*easyemi"),
        Regex("(?i)just few steps away.*insta emi card"),
        Regex("(?i)step away from your.*0 down payment"),
        Regex("(?i)test drive will be with you soon.*complete your payment on the cars24"),
        Regex("(?i)sale ends tomorrow.*cashback with paytm upi"),
        Regex("(?i)claim your rs.*gift voucher.*spend min"),
        Regex("(?i)get flat\\s+\\d+%\\s+back up to rs.*on upi payments on electronics"),
        Regex("(?i)buy jewellery above rs.*get\\s+\\d+%\\s+back up to rs"),
        Regex("(?i)get 10% back up to rs.*on hotel bookings"),
        Regex("(?i)price drop alert!.*for only rs"),
        Regex("(?i)limited period alert!.*swiggy one lite"),
        Regex("(?i)big savings alert!.*times prime"),
        Regex("(?i)goat battle alert!.*times prime for rs"),
        Regex("(?i)get hdfc bank sms alert for upi txn above"),
        Regex("(?i)enjoy 10% instant discount at.*with your.*credit card"),
        Regex("(?i)get flat rs.*on your 1st payment.*link your bank.*navi upi"),
        Regex("(?i)credit card with limit upto rs.*can be approved"),
        Regex("(?i)lowest emi starting at rs.*big tv days"),
        Regex("(?i)pre-approved loan upto rs.*on flipkart"),
        Regex("(?i)earn \\d+ neucoins.*upi payments above rs"),
        Regex("(?i)points have been pre credited|pre-credited points|pre credited pts"),
        Regex("(?i)credited to your account!\\s*get up to rs.*off when you pay your bill"),
        Regex("(?i)cleartrip bonus!\\s*rs\\s*\\d+ free cash credited"),
        Regex("(?i)added to your cleartrip wallet"),
        Regex("(?i)thanks for applying.*loan request with"),
        Regex("(?i)kota.*amazon gift voucher by downloading"),
        Regex("(?i)use your cc to make vendor payments upto rs"),
        Regex("(?i)an ajio luxe treat.*credited to your account"),
        Regex("(?i)your tira account is credited with rs.*coupon"),
        Regex("(?i)thank you for applying for magnus master"),
        Regex("(?i)to proceed with your jiofiber order"),
        Regex("(?i)kotak bank app is activated for"),
        Regex("(?i)recharge your jio no"),
        Regex("(?i)recharge today on amazon.*jio no"),
        Regex("(?i)recharge now on phonepe"),
        Regex("(?i)don't miss!recharge now on phonepe"),
        Regex("(?i)december triple bonanza.*navi personal loan"),
        Regex("(?i)exclusive offer alert: as navi turns"),
        Regex("(?i)free amazon vouchers: congratulations.*navi"),
        Regex("(?i)send money to anyone using payzapp upi and get rs"),
        Regex("(?i)make a upi payment using your rupay credit card & get upto rs"),
        Regex("(?i)exclusive offer alert.*limited period offer"),
        Regex("(?i)claim your amazon voucher for rs.*register for a upi id"),
        Regex("(?i)congratulations! you have received.*gift code from hdfc bank rewards"),
        Regex("(?i)congratulations! you are now eligible for a complimentary amazon pay gift card"),
        Regex("(?i)congratulations! here is your voucher from citi"),
        Regex("(?i)congratulations! you have saved rs.*via.*grab deals"),
        Regex("(?i)unwrap your (?:christmas|new year) gift: no joining fee"),
        Regex("(?i)shop, dine & travel with.*get \\d+ points on every rs"),
        Regex("(?i)mobikwik bonus offer"),
        Regex("(?i)dear user, credit card offer!"),
        Regex("(?i)congratulations! your zepto wallet has been credited"),
        Regex("(?i)promo offer amount of rs.*credited to your milkbasket wallet"),
        Regex("(?i)token of our love.*credited.*to your wallet.*play on mpl"),
        Regex("(?i)avoid rs.*penalty! file itr now with cleartax"),
        Regex("(?i)rs.*cashback credited to your bharatnxt account"),
        Regex("(?i)debited from pvr app.*inr \\d+ off for your first app transaction"),
        Regex("(?i)download our all-inclusive mi store app"),
        Regex("(?i)financial needs can come suddenly"),
        Regex("(?i)refund of rs.*has been initiated against your booking"),
        Regex("(?i)car is no longer available"),
        Regex("(?i)congratulations! you have spent rs.*in this membership year on citi card"),
        Regex("(?i)recharge today on paytm, your jio no"),
        Regex("(?i)idfc first lifetime free credit card"),
        Regex("(?i)refyne"),
        Regex("(?i)your feb rent is due.*pay now.*nobr"),
        Regex("(?i)continue to pay rent with credit card on nobroker"),
        Regex("(?i)transaction successfully done of rs.*to your rummy"),
        Regex("(?i)eazydiner account.*upgraded with credit card gift"),
        Regex("(?i)unlock your pre-qlf citi bank credit card"),
        Regex("(?i)get 10% off on zomato.*pre-qualified scb"),
        Regex("(?i)hope you are enjoying the various benefits of a citi relationship"),
        Regex("(?i)\\d+mgcash expires"),
        Regex("(?i)hackathon alert"),
        Regex("(?i)consult apollo doctors.*get rs"),
        Regex("(?i)thank you for applying for vistara"),
        Regex("(?i)bajaj finserv insta emi card generated"),
        Regex("(?i)saleendstonight.*1mgcash"),
        Regex("(?i)intdane cylinder.*complete your\\s+payment on amazon"),
        Regex("(?i)get rs.*disbursed instantly with kotak personal loan"),
        Regex("(?i)brew-tiful.*times prime"),
        Regex("(?i)flat rs.*off on times prime membership"),
        Regex("(?i)get rs.*amazon pay gift card on min cumulative emi spends"),
        Regex("(?i)this festive month shop with citi bank credit card"),
        Regex("(?i)hdfc bank campaign- your redemption request"),
        Regex("(?i)credit limit upto rs.*lakh.*dual benefits"),
        Regex("(?i)grab your pre-qualified life time free axis card"),
        Regex("(?i)you earned rs.*oneapollo health credits"),
        Regex("(?i)dear user,.*welcome bonus from.*rummy"),
        Regex("(?i)chahiye instant salary now\\? get it on refyne"),
        Regex("(?i)top-up balance alert: your current top-up balance for jio"),
        Regex("(?i)airtel alert! your rs\\d+ pack"),
        Regex("(?i)airtel alert! your airtel mobile pack"),
        Regex("(?i)due date for airtel digitaltv"),
        Regex("(?i)payment is still being processed"),
        Regex("(?i)welcome to axis mobile\\. current txn limit"),
        Regex("(?i)free yourself from expensive bills using your axis bank card"),
        Regex("(?i)consult apollo doctors.*instant off"),
        Regex("(?i)payment of rs.*via credit card is still being processed"),
        Regex("(?i)referral toh bas bahana hai"),
        Regex("(?i)get funds at the snap of your finger.*instant loan"),
        Regex("(?i)ola select membership is temporarily unavailable"),
        Regex("(?i)want to get an annual cashback of rs.*au credit card"),
        Regex("(?i)get instant cashback upto rs.*shopping and travel booking"),
        Regex("(?i)shop & travel using your hdfc bank debit card on payzapp"),
        Regex("(?i)happy diwali! get quick cash upto rs.*encash"),
        Regex("(?i)insurance for your.*has expired"),
        Regex("(?i)exclusively for you: rs.*cashback.*rupay credit card on paytm"),
        Regex("(?i)limited-time only!get rs.*cashback on your .*st txn"),
        Regex("(?i)savings alert! get rs.*instant off on bigbasket"),
        Regex("(?i)data usage alert!"),
        Regex("(?i)alert! \\d+% of available data exhausted"),
        Regex("(?i)\\d+%\\s+alert:.*data"),
        Regex("(?i)alert 100%:.*data is consumed"),
        Regex("(?i)alert!.*daily high speed data limit"),
        Regex("(?i)pay via cash or upi.*awb:"),
        Regex("(?i)arriving today!\\s*awb:"),
        Regex("(?i)unable to deliver the monthly e-statement"),
        Regex("(?i)file your itr now on"),
        Regex("(?i)fastag for vehicle .+ (?:is|currently) inactive"),
        Regex("(?i)monthly free cash (?:withdrawal|deposit) limit"),
        Regex("(?i)add money limit has been updated"),
        Regex("(?i)otp based cash withdrawal facility"),
        Regex("(?i)don't miss out monsoon delight from fibe"),
        Regex("(?i)dear user, month end is hard but not when quikr"),
        Regex("(?i)get an exclusive rs.*voucher! how\\? just sp"),
        Regex("(?i)hey - remember how good it feels to save money"),
        Regex("(?i)you know what feels really good\\? staying on track"),
        Regex("(?i)navi launches health insurance"),
        Regex("(?i)hey, your electricity bill.*use code: save50"),
        Regex("(?i)#saleendstonight redeem your rs.*1mgcash"),
        Regex("(?i)saleendstonight redeem your"),
        Regex("(?i)just few steps away.*insta emi card"),
        Regex("(?i)rs.*voucher for you! shop electronics"),
        Regex("(?i)mg hector you want to test drive"),
        Regex("(?i)unlock your pre-qualified citi bank credit card"),
        Regex("(?i)financial backup plan gives you piece of mind"),
        Regex("(?i)sell your car with cars"),
        Regex("(?i)loving that toyota etios.*loan option"),
        Regex("(?i)get a loan with zero down payment at cars"),
        Regex("(?i)get an exclusive rs.*voucher.*just spend rs"),
        Regex("(?i)big savings alert! flat rs.*off on times prime"),
        Regex("(?i)your runway rewards a/c ending"),
        Regex("(?i)runway rewards a/c ending"),
        Regex("(?i)to make rent payments using your rbl bank credit card"),
        Regex("(?i)welcome to axis mobile! current txn limit"),
        Regex("(?i)processing fee of rs.*will be levied on all emi"),
        Regex("(?i)alert: consult apollo doctors"),
        Regex("(?i)saleendstonight redeem your rs.*mgcash"),
        Regex("(?i)ur nst upi txn of rs.*frm sbin"),
        Regex("(?i)you've chosen to repay your card dues"),
        Regex("(?i)get an exclusive rs.*voucher.*how\\? just spend"),
        Regex("(?i)only for few days lifetime axis my zone"),
        Regex("(?i)noise smart watch worth rs.*welcome gift"),
        Regex("(?i)download bajaj finserv app.*cashback up to"),
        Regex("(?i)vijay sales & bajaj finserv brings you cashback"),
        Regex("(?i)emis are irritating.*skip an emi with quikr"),
        Regex("(?i)thank you for applying for axis bank magnus"),
        Regex("(?i)step away from your hyundai i20"),
        Regex("(?i)nfo closes tomorrow.*start investing"),
        Regex("(?i)taj experiences e-gift card worth"),
        Regex("(?i)get extra rs.*off on appliances"),
        Regex("(?i)knock knock.*earn cashback.*refer them"),
        Regex("(?i)hdfc preferred benefits are waiting"),
        Regex("(?i)flash sale alert.*wakefit"),
        Regex("(?i)clix is offering you a low-interest loan"),
        Regex("(?i)galaxy z fold.*emi starting"),
        Regex("(?i)long weekend alert.*zingbus"),
        Regex("(?i)axis privilege credit card.*travel voucher on activation"),
        Regex("(?i)welcome bonus from a23 rummy"),
        Regex("(?i)shoprite credit card.*has been issued with benefits"),
        Regex("(?i)sell your car at a great price"),
        Regex("(?i)charges for 'extension' is rs.*with reference to your"),
        Regex("(?i)loving that toyota etios"),
        Regex("(?i)you can get your car financed either by uploading"),
        Regex("(?i)rs.*voucher for you! shop electronics\\|education"),
        Regex("(?i)bajaj finance insta emi card"),
        Regex("(?i)big savings alert! flat rs.*times prime"),
        Regex("(?i)sale ends tomorrow! get 15% off on medicines"),
        Regex("(?i)#saleendstonight"),
        Regex("(?i)looking for instant cash loan\\? fibe"),
        Regex("(?i)loan application with cars24.com was not approved"),
        Regex("(?i)early access alert! giva"),
        Regex("(?i)get your my zone axis bank credit card"),
        Regex("(?i)celebrate world cup with shopping treats"),
        Regex("(?i)cashback upto rs.*avit digital"),
        Regex("(?i)rs.*off on nobroker pay"),
        Regex("(?i)pin based fraud on your debit"),
        Regex("(?i)beware of fraudsters, cover your credit debit card"),
        Regex("(?i)zingbus alert:"),
        Regex("(?i)get coverage of rs.*fraud on your"),
        Regex("(?i)prefr & get direct transfer"),
        Regex("(?i)get 10% cashback on spends over rs.*neucard"),
        Regex("(?i)biggest sale ever @ shoppers stop"),
        Regex("(?i)only aadhar card required to avail personal loan"),
        Regex("(?i)get cash loan upto rs.*no paperwork"),
        Regex("(?i)update the latest bhim app to get upto rs"),
        Regex("(?i)new launch wednesday alert!.*wakefit"),
        Regex("(?i)fill your idfc credit card application"),
        Regex("(?i)axis bank atlas credit card"),
        Regex("(?i)lightning-fast paytm experience"),
        Regex("(?i)thanks for completing your caratlane profile"),
        Regex("(?i)earned rs.*caratlane xclusive"),
        Regex("(?i)pre approved loan of rs.*get the amount in your bank"),
        Regex("(?i)low emi- get instant personal loans"),
        Regex("(?i)akshaya tritiya special offers with your sbi credit card"),
        Regex("(?i)reward of rs.*on your 1st payment.*navi upi"),
        Regex("(?i)price drop alert!.*times prime"),
        Regex("(?i)get 10% instant discount at myntra"),
        Regex("(?i)ajio big bold sale"),
        Regex("(?i)voucher for using your hdfc bank credit card.*is"),
        Regex("(?i)cashback countdown!.*payzapp"),
        Regex("(?i)save up to rs.*on iphone"),
        Regex("(?i)cliq cash in your wallet has been extended"),
        Regex("(?i)limited period alert!.*swiggy one lite"),
        Regex("(?i)eoss alert!.*cover story"),
        Regex("(?i)loan alert! your niro loan"),
        Regex("(?i)lifetime free rio rupay credit card"),
        Regex("(?i)designed for the discerning traveler.*times black"),
        Regex("(?i)epic face off alert!.*times prime"),
        Regex("(?i)unlock domestic lounge access on your hdfc bank credit card"),
        Regex("(?i)alert! 100% of available data exhausted"),
        Regex("(?i)claim rs.*voucher for activating hdfc bank credit card"),
        Regex("(?i)tira alert: extra 5% off at checkout"),
        Regex("(?i)get an exclusive rs.*voucher.*one online txn"),
        Regex("(?i)get extra rs.*off on led tvs"),
        Regex("(?i)weekend alert!.*zingbus"),
        Regex("(?i)^rs\\.?\\s*[\\d,#]+\\s+voucher for you"),
        Regex("(?i)voucher for you! shop electronics\\|education\\|furniture"),
        Regex("(?i)get an exclusive rs.*voucher.*one online txn with your hdfc bank"),
        Regex("(?i)claim your rs.*gift voucher! just spend min"),
        Regex("(?i)price drop alert!.*disney\\+ hotstar"),
        Regex("(?i)limited period alert! enjoy 6 months of swiggy one lite"),
        Regex("(?i)goat battle alert! get times prime for rs"),
        Regex("(?i)big savings alert! flat rs.*off on times prime \\+ additional"),
        Regex("(?i)you're just 1 step away from your"),
        Regex("(?i)important update! get cash loan upto rs.*l&t"),
        Regex("(?i)fill your idfc lifetimefree credit card application"),
        Regex("(?i)thanks for shopping with caratlane! you've just earned"),
        Regex("(?i)thank you for applying for axis bank axis bank magnus"),
        Regex("(?i)ready for your welcome gift\\? get noise smart watch"),
        Regex("(?i)alert! 100% of available data exhausted"),
        Regex("(?i)available data exhausted as on"),
        Regex("(?i)exclusive rs.*voucher.*one online txn with your hdfc bank debit card"),
        Regex("(?i)wake up!! long weekend alert"),
        Regex("(?i)sale ends tomorrow! get 15% off on medicines, 5-hour delivery"),
        Regex("(?i)gift voucher! just spend min\\. rs\\.20,000"),
        Regex("(?i)get cash loan upto rs\\.5,00,000"),
        Regex("(?i)for only rs\\.\\s*$"),
        Regex("(?i)price drop alert!.*for only rs"),
        Regex("(?i)swiggy one lite to elevate your cravings"),
        Regex("(?i)flat rs\\.550 off on times prime \\+ additional cashback"),
        Regex("(?i)goat battle alert! get times prime for rs\\.699"),
        Regex("(?i)get an exclusive rs\\.\\d+ voucher"),
        Regex("(?is)dear customer\\s*sale ends tomorrow.*15% off on medicines"),
        Regex("(?is)claim your rs.*gift voucher.*spend min\\. rs\\.20,000"),
        Regex("(?is)price drop alert!.*for only rs"),
        Regex("(?is)goat battle alert!.*times prime for rs\\.699"),
        // parse-missed-money.csv — Rs/credited/payment promos (non-transactional)
        Regex("(?i)get personal loan upto rs.*funds credited into your account in just \\d+ mins"),
        Regex("(?i)personal loan upto rs.*credited into your account in just \\d+ mins"),
        Regex("(?i)\\baxio\\.co/"),
        Regex("(?i)refund of rs.*\\bas a promo code\\b"),
        Regex("(?i)rs\\.?\\s*[\\d,#]+\\s+credited to your a/c.*apply code"),
        Regex("(?i)rs\\.?\\s*[\\d,#]+\\s+credited!\\s*use code"),
        Regex("(?i)exclusively for you:\\s*rs.*cashback"),
        Regex("(?i)super offer is waiting for you(?: on paytm)?"),
        Regex("(?i)get flat rs\\.?\\s*[\\d,]+\\s+cashback.*rupay credit card.*phonepe"),
        Regex("(?i)unlock rs.*amazon gift voucher by downloading.*kotak"),
        Regex("(?i)rs\\.?\\s*[\\d,#]+\\s+added to your cleartrip wallet"),
        Regex("(?i)digital india sale.*cashback.*upi payments"),
        Regex("(?i)cashback up to rs\\s*[\\d,]+"),
        Regex("(?i)download bajaj finserv app.*cashback"),
        Regex("(?i)kotak bank app is activated for.*limited to rs"),
        // Jio recharge cashback via Amazon / Paytm (JK-620016, TM-CARSTF audit cluster)
        Regex("(?i)recharge your jio no.*today on amazon.*daily rewards"),
        Regex("(?i)recharge today on amazon, your jio no.*cashback on shopping"),
        Regex("(?i)refund of rs.*has been initiated against your booking of .+ on cars24"),
        Regex("(?i)\\bcan be credited in your account at maturity\\b"),
        Regex("(?i)\\btax benefit by investing\\b.*\\bto know more\\b"),
        Regex("(?i)bajaj finance personal loan"),
        Regex("(?i)credited in just\\s+\\d+\\s+min.*minimum documents"),
        Regex("(?i)credited to your loan account.*\\bmarketing\\b"),
        Regex("(?i)personal loan rs.*\\b(?:vap1\\.in|rupeeq\\.|trku\\.in)\\b"),
        Regex("(?i)thanks for payment of rs.*wallet money net balance"),
        Regex("(?i)app\\.cradlee\\.com"),
    )

    private val MONEY_KEYWORDS = TxnLexicon.CLASSIFIER_MONEY_KEYWORDS

    private val WITHOUT_OTP_PIN = Regex("(?i)without\\s+(?:pin/)?otp")

    /** Branded wallet expiry — not money movement. */
    private val IGNORE_NON_FINANCIAL = listOf(
        Regex("(?i)power\\s+cash\\s+wallet.*\\bexpire"),
        Regex("(?i)power\\s+cash.*\\bexpires\\s+today"),
        Regex("(?i)\\bwallet\\b[^.\\n]{0,80}\\bwill\\s+expire\\b"),
        Regex("(?i)\\bexpires\\s+today\\b[^.\\n]{0,40}\\bwallet\\b"),
    )

    fun isOtp(body: String): Boolean =
        body.lowercase().let { lower -> OTP_BODY_GATED.any { it.containsMatchIn(body, lower) } } &&
            !(body.contains("without", ignoreCase = true) && WITHOUT_OTP_PIN.matchesPart(body))

    fun isPromotional(sender: String, body: String): Boolean {
        val normalizedSender = normalizeSenderHeader(sender)
        if (normalizedSender.endsWith("-P")) return true
        return promoBody(body)
    }

    /**
     * Per-thread memo of the last SMS seen: one SMS is classified several times during parse+derive
     * (classify, marketing check, inbox label), and PROMO_BODY alone is ~365 regexes.
     * Keyed on the body *instance* so a different SMS with equal text is still recomputed cheaply.
     */
    private class Memo {
        var promoBody: String? = null
        var promo = false
        var kindSender: String? = null
        var kindBody: String? = null
        var kind: SmsKind = SmsKind.IGNORE
    }
    private val memo = ThreadLocal.withInitial { Memo() }
    private val OTP_BODY_GATED by lazy { OTP_BODY.map { GatedRegex(it) } }
    private val PROMO_BODY_GATED by lazy { PROMO_BODY.map { GatedRegex(it) } }

    private fun promoBody(body: String): Boolean {
        val m = memo.get()
        if (m.promoBody === body) return m.promo
        val lower = body.lowercase()
        val r = PROMO_BODY_GATED.any { it.containsMatchIn(body, lower) }
        m.promoBody = body
        m.promo = r
        return r
    }

    /** Marketing SMS with Rs amounts; excludes from financial-looking IGNORE in audit harness. */
    fun isPromoAuditNoise(sender: String, body: String): Boolean = isPromotional(sender, body)

    /** OTP SMS are ignored for money parsing — but a bill/due reminder carrying a "do not share OTP" line is not one. */
    private fun isOtpMessage(body: String): Boolean =
        isOtp(body) && !(OtpExtractor.isBillOrDueReminder(body) && OtpExtractor.extractCode(body) == null)

    private fun hasAmount(body: String): Boolean =
        AMOUNT.matchesPart(body) ||
            BARE_AMOUNT_AFTER_VERB.matchesPart(body) ||
            AMOUNT_BEFORE_INR.matchesPart(body) ||
            FX_AMOUNT.matchesPart(body) ||
            TxnLexicon.classifierHasAmount(body)

    /** Telecom prepaid usage meters ("Voice Call Used … Charged: Rs 1.20 Balance: Rs 40") — not account money. */
    private val USAGE_METER = Regex("(?i)\\b(?:voice\\s+)?call\\s+used\\b|\\bpack\\s+used\\b|\\bdata\\s+used\\b|\\bcall\\s+cost\\s*:|^\\s*sms\\s+charged\\s*:")
    private val ACCOUNT_REF = Regex("(?i)\\ba/c\\b|\\baccount\\b|\\bcard\\b|\\bupi\\b")

    /** Marketing / survey / booking-confirmation language: money words here are not account movements. */
    private val NON_TXN_CONTEXT = Regex(
        "(?i)\\b(?:click|shop\\s+now|collection|festive|sale\\b|offer|exclusive|redeem|survey|" +
            "answer\\s+this|tell\\s+us|thank\\s+you\\s+for\\s+booking|booking\\s+id|loyalty|club\\s+wallet|" +
            "power\\s+club|reward\\s+points?\\s+(?:worth|of)|coupon|discount|free\\s+on\\s+purchase|shopping\\s+spree|" +
            "worth\\s+rs|avail\\s+up\\s*to|gets?\\s+(?:you\\s+)?up\\s*to|flat\\s+\\d+\\s*%|\\d+\\s*%\\s+off|rs\\.?\\s*[\\d,]+(?:\\.\\d+)?\\s+off|" +
            "on\\s+purchase\\s+of|warm\\s+wishes|festival|\\w+cash\\s+added|free\\s+wallet\\s+cash|wallet\\s+cash\\s+expir\\w*|" +
            "token\\s+of\\s+our\\s+love|we\\s+like\\s+you)\\b",
    )
    /** Evidence of a real account movement that overrides marketing language. */
    private val STRONG_TXN_REF = Regex(
        "(?i)\\ba/c\\b|\\bacct\\b|card\\s+(?:ending|no|xx|\\*\\*)|upi\\s*ref|\\bref\\s*no\\b|txn\\s*id|" +
            "\\bdebited\\b|\\bcredited\\b|\\bspent\\b|card\\s+\\d{4}\\b|fastag|folio",
    )

    fun classify(sender: String, body: String): SmsKind {
        val m = memo.get()
        if (m.kindBody === body && m.kindSender == sender) return m.kind
        val k = classifyUncached(sender, body)
        m.kindBody = body
        m.kindSender = sender
        m.kind = k
        return k
    }

    private fun classifyUncached(sender: String, body: String): SmsKind {
        val normalizedSender = normalizeSenderHeader(sender)
        if (PHONE_SENDER.matches(sender.trim())) return SmsKind.IGNORE
        if (USAGE_METER.matchesPart(body) && !ACCOUNT_REF.matchesPart(body)) return SmsKind.IGNORE
        if (normalizedSender.endsWith("-P")) return SmsKind.IGNORE
        if (isOtpMessage(body)) return SmsKind.IGNORE
        if (ParseHelpers.isBankOperationalOrSecuritySms(body)) return SmsKind.IGNORE
        if (ParseHelpers.isConsumerBillDue(body)) return SmsKind.FINANCIAL
        if (NON_TXN_CONTEXT.matchesPart(body) && !STRONG_TXN_REF.matchesPart(body)) return SmsKind.IGNORE
        if (promoBody(body)) return SmsKind.IGNORE
        if (IGNORE_NON_FINANCIAL.any { it.matchesPart(body) }) return SmsKind.IGNORE
        if (ParseHelpers.isStatementOrBillDue(body)) return SmsKind.FINANCIAL
        if (ParseHelpers.isHighPriorityCardBillSms(body)) return SmsKind.FINANCIAL
        if (SmsRules.contains("(?i)toll\\s+dues", body) && hasAmount(body)) return SmsKind.FINANCIAL
        if (ParseHelpers.isWalletLedgerMovement(body) && hasAmount(body)) return SmsKind.FINANCIAL
        if (ParseHelpers.isWalletBalancePayment(body) && hasAmount(body)) return SmsKind.FINANCIAL
        if (ParseHelpers.isUpcomingOrReminder(body) && hasAmount(body)) return SmsKind.FINANCIAL
        if (ParseHelpers.isBalanceStatement(body)) return SmsKind.FINANCIAL

        val senderKey = senderKey(sender)
        if (senderKey == "HUBLMN" &&
            HUBLMN_FINANCIAL.matchesPart(body) &&
            hasAmount(body)
        ) {
            return SmsKind.FINANCIAL
        }

        val senderOk = DLT_SENDER.matches(normalizedSender.uppercase())
        val hasKeyword = MONEY_KEYWORDS.matchesPart(body)
        val hasAmt = hasAmount(body)

        // A posted account movement (amount + a/c + debited/credited) from a registered bank sender is money
        // even without the usual keywords. Only for registered senders: phone numbers can be spoofed.
        if (senderOk && hasAmt && STRONG_TXN_REF.matchesPart(body) &&
            SmsRules.contains("(?i)\\ba/c\\b|\\baccount\\b", body) &&
            SmsRules.contains("(?i)\\bdebited\\b|\\bcredited\\b", body)
        ) {
            return SmsKind.FINANCIAL
        }

        return if (senderOk && hasKeyword && hasAmt) SmsKind.FINANCIAL else SmsKind.IGNORE
    }

    /** "AX-HDFCBK-S" -> "HDFCBK"; "AD-SBYONO-S" -> "SBYONO". */
    fun senderKey(sender: String): String {
        senderKeyCache[sender]?.let { return it }
        val upper = normalizeSenderHeader(sender)
        val withType = DLT_WITH_TYPE.findPart(upper)?.groupValues?.get(1)
        val match = DLT_SENDER_KEY.findPart(upper)
        var result = (withType ?: match?.groupValues?.get(2) ?: upper).uppercase()
        PRINCIPAL_WITH_TYPE.findPart(result)?.let { result = it.groupValues[1].uppercase() }
        if (senderKeyCache.size < SENDER_CACHE_MAX) {
            senderKeyCache.putIfAbsent(sender, result)
        }
        return result
    }
}
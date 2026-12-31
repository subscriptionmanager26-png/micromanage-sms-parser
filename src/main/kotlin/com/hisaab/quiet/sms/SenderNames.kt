package com.hisaab.quiet.sms

import com.hisaab.quiet.parse.findPart
import com.hisaab.quiet.parse.matchesPart
import com.hisaab.quiet.parse.SmsRules
import java.util.Locale

/** Curated DLT sender headers → display names; signature + numeric-short-code fallbacks. */
object SenderNames {
    private val table: Map<String, String> = buildMap {
        // Banks
        put("HDFCBK", "HDFC Bank")
        put("HDFCBN", "HDFC Bank")
        put("HDFCCC", "HDFC Bank")
        put("HDFCIN", "HDFC Bank")
        put("ICICIB", "ICICI Bank")
        put("ICICIT", "ICICI Bank")
        put("ICICIBANK", "ICICI Bank")
        put("ICICIP", "ICICI Bank")
        put("AXISBK", "Axis Bank")
        put("AXISBN", "Axis Bank")
        put("SBIBNK", "SBI")
        put("SBIPSG", "SBI")
        put("SBICRD", "SBI Card")
        put("SBIINB", "SBI")
        put("KOTAKB", "Kotak Bank")
        put("KOTAKP", "Kotak Bank")
        put("YESBNK", "Yes Bank")
        put("IDFCFB", "IDFC First Bank")
        put("IDFCBK", "IDFC First Bank")
        put("PNBANK", "PNB")
        put("CANBNK", "Canara Bank")
        put("BOIIND", "Bank of India")
        put("UNIONB", "Union Bank")
        put("INDUSB", "IndusInd Bank")
        put("RBLBNK", "RBL Bank")
        put("FEDERL", "Federal Bank")
        put("CSBANK", "CSB Bank")
        put("BANDHN", "Bandhan Bank")
        put("AUDBNK", "AU Small Finance Bank")
        put("BOBTXN", "Bank of Baroda")
        put("BOBMSG", "Bank of Baroda")
        put("IOBCHN", "Indian Overseas Bank")
        put("UCOBNK", "UCO Bank")
        put("CENTBK", "Central Bank")
        put("PSBANK", "Punjab & Sind Bank")
        put("MAHBNK", "Bank of Maharashtra")
        put("KARNBK", "Karnataka Bank")
        put("CUBANK", "City Union Bank")
        put("TMBANK", "Tamilnad Mercantile Bank")
        put("DBSBNK", "DBS Bank")
        put("SCBANK", "Standard Chartered")
        put("HSBCIN", "HSBC")
        put("CITIBK", "Citibank")
        put("AMEXIN", "American Express")

        // Cards / wallets
        put("AMEXCR", "American Express")
        put("BAJAJF", "Bajaj Finserv")
        put("BAJAJM", "Bajaj Finance")
        put("ONECRD", "OneCard")
        put("SLICEP", "slice")
        put("PAYTMP", "Paytm")
        put("PHONEP", "PhonePe")
        put("GOPAYT", "Google Pay")
        put("AMAZNP", "Amazon Pay")
        put("MOBIKW", "MobiKwik")
        put("FREECH", "Freecharge")
        put("CREDCL", "CRED")

        // Telcos
        put("AIRTEL", "Airtel")
        put("AIRINF", "Airtel")
        put("VILIND", "Vi")
        put("IDEA", "Vi")
        put("JIOINF", "Jio")
        put("RELIJI", "Jio")
        put("BSNLNG", "BSNL")
        put("MTNLBK", "MTNL")

        // Brokers / depositories
        put("CDSLTX", "CDSL")
        put("CDSLEV", "CDSL")
        put("CDSLIN", "CDSL")
        put("NSETRA", "NSE")
        put("NSESMS", "NSE")
        put("BSELTD", "BSE")
        put("BSEMSG", "BSE")
        put("ZERODH", "Zerodha")
        put("GROWW", "Groww")
        put("UPSTOX", "Upstox")
        put("ANGELB", "Angel One")
        put("ICICIS", "ICICI Direct")
        put("HDFCSC", "HDFC Securities")
        put("KOTAKS", "Kotak Securities")
        put("SBISVG", "SBI Securities")
        put("NOMURA", "Nomura")
        put("MOTILA", "Motilal Oswal")
        put("SHAREK", "Sharekhan")
        put("FIVEPS", "5paisa")

        // MF RTAs
        put("CAMSKF", "CAMS")
        put("KFINMF", "KFintech")
        put("KARVYF", "Karvy")
        put("FRANKL", "Franklin Templeton")
        put("HDFCMF", "HDFC MF")
        put("ICICMF", "ICICI Prudential MF")
        put("SBIMFD", "SBI MF")
        // Brands whose header doesn't spell their name (checked against a real inbox, Dec 2026).
        put("YESMDM", "YesMadam"); put("VAAHAN", "Parivahan"); put("ECHALN", "Parivahan e-Challan"); put("DELTRF", "Delhi Traffic Police"); put("PUCDEL", "Delhi Transport Dept")
        put("BMSHOW", "BookMyShow"); put("VANHEU", "Van Heusen"); put("PLFSHN", "Pantaloons")
        put("SMRTBY", "SmartBuy"); put("TPRIME", "Times Prime"); put("MPLPRO", "MPL")
        put("IPRUMF", "ICICI Prudential MF"); put("NIMFND", "Nippon India MF"); put("CARSTF", "Cars24")
        put("BLUDRT", "Blue Dart"); put("SAMSNG", "Samsung"); put("HYNDAI", "Hyundai")
        put("TNCARD", "Tata Neu Card"); put("FCTZEN", "Shoppers Stop"); put("SHPRKT", "Shiprocket")
        put("NAVIHQ", "Navi"); put("IPAYTM", "Paytm"); put("AXISMR", "Axis Bank"); put("ADHAAR", "Aadhaar")
        put("MNYTAP", "MoneyTap"); put("LEGLTY", "Leegality"); put("GYFTRR", "GyFTR"); put("CREDIN", "CRED")
        put("IMPINF", "Airtel DTH"); put("BBDALY", "bbdaily"); put("MMTRIP", "MakeMyTrip"); put("EKARTL", "Ekart")
        put("TATANU", "Tata Neu"); put("HOUSNG", "Housing.com"); put("INYKAA", "Nykaa"); put("ECROMA", "Croma")
        put("PANTLS", "Pantaloons"); put("MAXFSN", "Max Fashion"); put("ICROCS", "Crocs"); put("MLKBKT", "Milkbasket")
        put("SLCEIT", "slice"); put("EDIGIO", "Digio"); put("LALPAT", "Dr Lal PathLabs"); put("ZRODHA", "Zerodha")
        put("BYJUSC", "BYJU'S"); put("LNKART", "Lenskart"); put("VONEMG", "Tata 1mg"); put("RZRPAY", "Razorpay")
        put("AXISMF", "Axis MF")
        put("KOTAMF", "Kotak MF")
        put("NTMFND", "Nippon India MF")
        put("DSPMF", "DSP MF")
        put("PARAGP", "Parag Parikh MF")
        put("MIRAEA", "Mirae Asset MF")

        // Insurance
        put("LICIND", "LIC")
        put("HDFCLI", "HDFC Life")
        put("ICICLP", "ICICI Lombard")
        put("MAXLIF", "Max Life")
        put("SBILIF", "SBI Life")
        put("TAGINS", "Tata AIG")
        put("TAGINF", "Tata AIG")
        put("STARHL", "Star Health")
        put("CAREHL", "Care Health")
        put("ACKO", "Acko")
        put("DIGINS", "Digit Insurance")

        // E-commerce / retail
        put("AMAZON", "Amazon")
        put("AMZONL", "Amazon")
        put("FLPKRT", "Flipkart")
        put("FKRTCN", "Flipkart")
        put("MYNTRA", "Myntra")
        put("NYKAAA", "Nykaa")
        put("NYKAFX", "Nykaa")
        put("TATLUX", "Tata CLiQ Luxury")
        put("TALUXE", "Tata CLiQ Luxury")
        put("MYCLIQ", "Tata CLiQ")
        put("TATACL", "Tata CLiQ")
        put("TCLIQ", "Tata CLiQ")
        put("RELANC", "Reliance Digital")
        put("JIOMRT", "JioMart")
        put("BIGBKT", "bigbasket")
        put("DMART", "DMart")
        put("SHOPCP", "Shoppers Stop")
        put("LIFEST", "Lifestyle")
        put("WESTID", "Westside")
        put("PUMA", "Puma")
        put("ADIDAS", "adidas")
        put("NIKEIN", "Nike")
        put("HMIND", "H&M")
        put("ZARAIN", "Zara")
        put("UNIQLO", "UNIQLO")
        put("DECATH", "Decathlon")
        put("CROMA", "Croma")
        put("VIJAYA", "Vijay Sales")
        put("PEPPER", "Pepperfry")
        put("URBANL", "Urban Ladder")
        put("FIRSTC", "FirstCry")
        put("MEESHO", "Meesho")
        put("SNAPDL", "Snapdeal")
        put("PAYTMM", "Paytm Mall")

        // Food / grocery
        put("SWIGGY", "Swiggy")
        put("SWGTNG", "Swiggy")
        put("SWIGIM", "Swiggy Instamart")
        put("ZOMATO", "Zomato")
        put("EATSIN", "Swiggy")
        put("DUNZO", "Dunzo")
        put("BLINKT", "Blinkit")
        put("ZEPTO", "Zepto")
        put("DOMINO", "Domino's")
        put("PIZZAH", "Pizza Hut")
        put("MCDIND", "McDonald's")
        put("KFCIND", "KFC")
        put("STBCKS", "Starbucks")
        put("EDINER", "EazyDiner")

        // Travel / mobility
        put("INDIGO", "IndiGo")
        put("SPICEJ", "SpiceJet")
        put("AIRIND", "Air India")
        put("MAKMYT", "MakeMyTrip")
        put("GOIBIB", "Goibibo")
        put("YATRA", "Yatra")
        put("IRCTC", "IRCTC")
        put("REDBUS", "redBus")
        put("OLACAB", "Ola")
        put("UBERIN", "Uber")
        put("RAPIDO", "Rapido")
        put("BLUSMA", "BluSmart")

        // Entertainment
        put("BKMYSP", "BookMyShow")
        put("NETFLX", "Netflix")
        put("PRIMEV", "Prime Video")
        put("HOTSTR", "Disney+ Hotstar")
        put("SPOTFY", "Spotify")
        put("YOUTUB", "YouTube")
        put("SONYLV", "Sony LIV")
        put("ZEE5", "ZEE5")

        // Utilities / gov / civic
        put("BESCOM", "BESCOM")
        put("MSEB", "MSEDCL")
        put("TATAPW", "Tata Power")
        put("ADANIE", "Adani Electricity")
        put("BWSSB", "BWSSB")
        put("INDANE", "Indane Gas")
        put("HPCL", "HP Gas")
        put("BHARAT", "Bharat Gas")
        put("FASTAG", "FASTag")
        put("NHAI", "NHAI FASTag")
        put("UIDAI", "UIDAI")
        put("ITD", "Income Tax")
        put("GSTN", "GST Network")
        put("EPFO", "EPFO")
        put("ESIC", "ESIC")
        put("NPCI", "NPCI")
        put("UPI", "UPI")

        // Fashion / jewellery / D2C
        put("GIVAIN", "GIVA")
        put("CARATB", "CaratLane")
        put("BLUSST", "BlueStone")
        put("LENSKT", "Lenskart")
        put("BOAT", "boAt")
        put("NOISE", "Noise")
        put("MAMAEA", "Mamaearth")
        put("SUGAR", "SUGAR Cosmetics")
        put("BOMBAY", "Bombay Shaving Company")

        // Tata / Reliance ecosystem
        put("MYTNEU", "Tata Neu")
        put("TNBPAY", "Tata Neu")
        put("TATAPO", "Tata Power")
        put("TCS", "TCS")
        put("RELIAN", "Reliance")
        put("JIOPAY", "Jio Payments")

        // Tech / productivity
        put("GOOGLE", "Google")
        put("MSFTIN", "Microsoft")
        put("ADOBE", "Adobe")
        put("DROPBX", "Dropbox")
        put("LINKDN", "LinkedIn")
        put("META", "Meta")
        put("WHATSAP", "WhatsApp")
        put("X", "X")
        put("SLACK", "Slack")
        put("NOTION", "Notion")
        put("OPENAI", "OpenAI")
        put("GITHUB", "GitHub")
        put("ATLASN", "Atlassian")
        put("ZOOM", "Zoom")
    }

    private val bodyBrandMentions = listOf(
        "Jio" to Regex("(?i)\\bjio\\b"),
        "Airtel" to Regex("(?i)\\bairtel\\b"),
        "Vi" to Regex("(?i)\\b(?:vi|vodafone idea)\\b"),
        "BSNL" to Regex("(?i)\\bbsnl\\b"),
        "Swiggy" to Regex("(?i)\\bswiggy\\b"),
        "Zomato" to Regex("(?i)\\bzomato\\b"),
        "Amazon" to Regex("(?i)\\bamazon\\b"),
        "Flipkart" to Regex("(?i)\\bflipkart\\b"),
        "Blinkit" to Regex("(?i)\\bblinkit\\b"),
        "Zepto" to Regex("(?i)\\bzepto\\b"),
        "HDFC Bank" to Regex("(?i)\\bhdfc\\b"),
        "ICICI Bank" to Regex("(?i)\\bicici\\b"),
        "SBI" to Regex("(?i)\\bsbi\\b"),
        "Axis Bank" to Regex("(?i)\\baxis bank\\b"),
    )

    private val trailingDashBrand = Regex(
        """(?m)[\-–—]\s*([A-Za-z][A-Za-z0-9&'. ]{0,28}[A-Za-z0-9])\.?\s*$""",
    )
    private val teamBrand = Regex(
        """(?i)[\-–—]\s*Team\s+([A-Za-z][A-Za-z0-9&'. ]{1,24})\.?\s*$""",
    )
    private val regardsBrand = Regex(
        """(?i)regards,?\s+([A-Za-z][A-Za-z0-9&'. ]{1,28})\.?\s*$""",
    )
    private val urlish = Regex("""(?i)https?://|www\.""")
    private val mostlyDigits = Regex("""^\d+$""")

    fun curatedName(senderKey: String): String? =
        table[senderKey.uppercase(Locale.ENGLISH)]

    fun signatureFromBody(body: String): String? {
        if (body.isBlank()) return null
        val tail = body.trimEnd()
        val candidates = listOfNotNull(
            trailingDashBrand.findPart(tail)?.groupValues?.getOrNull(1),
            teamBrand.findPart(tail)?.groupValues?.getOrNull(1),
            regardsBrand.findPart(tail)?.groupValues?.getOrNull(1),
        )
        for (raw in candidates) {
            val cleaned = raw.trim().trim('.')
            if (isValidSignatureBrand(cleaned)) {
                return titleCaseBrand(cleaned)
            }
        }
        return null
    }

    fun titleForNumericShortCode(sender: String, body: String): String? {
        val bare = sender.trim().removePrefix("+")
        if (!bare.all { it.isDigit() }) return null
        if (bare.length !in 4..8) return null
        bodyBrandMentions.firstOrNull { it.second.matchesPart(body) }?.first?.let { return it }
        signatureFromBody(body)?.let { return it }
        return "Service message"
    }

    private fun isValidSignatureBrand(brand: String): Boolean {
        if (brand.length !in 2..30) return false
        if (urlish.matchesPart(brand)) return false
        if (mostlyDigits.matches(brand.replace(" ", ""))) return false
        if (brand.count { it.isDigit() } > brand.length / 2) return false
        return brand.any { it.isLetter() }
    }

    private fun titleCaseBrand(brand: String): String {
        val trimmed = brand.trim()
        if (trimmed.any { it.isUpperCase() } && trimmed.any { it.isLowerCase() }) {
            return trimmed
        }
        return trimmed.split(SmsRules.regex("\\s+")).joinToString(" ") { word ->
            word.lowercase(Locale.ENGLISH).replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.ENGLISH) else ch.toString()
            }
        }
    }
}
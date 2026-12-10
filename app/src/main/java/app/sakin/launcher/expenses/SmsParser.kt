package app.sakin.launcher.expenses

enum class Direction { OUT, IN }

enum class Kind {
    PURCHASE, TRANSFER_OUT, TRANSFER_IN, CASHBACK, ATM, REPAYMENT, INSTALLMENT,
    /** A cancelled purchase / reversed transfer: cancels out the original. */
    REVERSAL,
    /** Paying off your own credit card: money moving between your accounts. */
    CARD_PAYMENT,
    /** Bank's bare "amount debited from your account" notice — usually repeats another SMS. */
    ACCOUNT_DEBIT,
    /** "Your salary has been credited" with no amount: you type it in. */
    SALARY_NOTICE,
    OTHER,
}

data class Sms(val id: Long, val sender: String, val body: String, val date: Long)

/** How a transaction counts in your totals. */
enum class Status { EXPENSE, INCOME, EXCLUDED }

data class Txn(
    val smsId: Long,
    val timestamp: Long,
    val sender: String,
    var amount: Double,
    val direction: Direction,
    val kind: Kind,
    /** Merchant for purchases, person for transfers; null when the rules couldn't tell. */
    val counterparty: String?,
    val body: String,
    var category: String? = null,
    /** Money moving between the owner's own accounts, or a card repayment — not new spending or income. */
    var internal: Boolean = false,
    /** Original amount when charged in a foreign currency, e.g. "USD 29.54". */
    val foreign: String? = null,
    /** Set for entries you added by hand. */
    val manualId: Long = 0,
    val note: String = "",
) {
    /** Stable id that survives re-reading the SMS inbox (and matches what the SMS receiver saw). */
    val key: String = if (manualId > 0) "manual#$manualId" else txnKey(sender, body)

    /** Effective status; [ExpenseRepository] overrides it with your saved choice. */
    var status: Status = defaultStatus()

    fun defaultStatus() = when {
        internal -> Status.EXCLUDED
        // A bare "debited from your account" notice doesn't say where the money went; it's usually a
        // transfer, FX or deposit. Not counted until you file it.
        kind == Kind.ACCOUNT_DEBIT -> Status.EXCLUDED
        direction == Direction.OUT -> Status.EXPENSE
        else -> Status.INCOME
    }

    /** Was the category / status set by you (vs. rules or AI)? */
    var userSet: Boolean = false
}

fun txnKey(sender: String, body: String) = "${sender.lowercase()}#${body.trim().hashCode()}"

/**
 * Rule-based parser for Egyptian bank / wallet SMS (EGBANK, HSBC, Bank NXT, MyFawry,
 * VF-Cash, …). Anything that looks financial but doesn't match a rule is returned in
 * [ParseOutcome.Unparsed] so the on-device model can extract it.
 */
object SmsParser {

    sealed interface ParseOutcome {
        data class Parsed(val txn: Txn) : ParseOutcome
        data class Unparsed(val sms: Sms) : ParseOutcome
        data object Ignored : ParseOutcome
    }

    private const val NUM = """(\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:\.\d+)?)"""
    private val CUR = """(?:EGP|LE|L\.E\.?|USD|جنيه|جنيها|ج\.م|جم|ج(?![\p{L}])|دولار(?: أمريكي)?)"""
    /** Amount followed by an Egyptian-pound or US-dollar marker, as Egyptian banks write it in Arabic. */
    private const val AR_AMT = """((?:\d+(?:[.,]\d+)*|\.\d+))\s*(جم|ج\.م|جنيه|ج|دولار أمريكي|دولار)"""

    private val amountRe = Regex("""(?i)(?:$CUR\s*$NUM|$NUM\s*$CUR)""")
    private val ignoreRe = Regex(
        """(?i)\b(otp|one[- ]time|verification code|use pin|password|pin\s*\d)\b|رمز|كود التفعيل|كلمة المرور|كلمة السر"""
    )
    private val promoRe = Regex("""(?i)(statement date|red points|points worth|total amt due|your order number|سوف يتم خصم|cashback up to|ليك لحد|استخدم|جدد باقتك|offer|discount|خصم يصل|عرض|reminder|is due|overdue|تذكير|يرجى|برجاء|متأخرات|لم يُسدد|لم يسدد)""")

    // --- Specific formats -------------------------------------------------------------
    private val ipnOutToPerson = Regex("""(?i)$NUM\s*(?:EGP)?\s*has been debited.*?via IPN to (.+?) on """)
    private val ipnOutGeneric = Regex("""(?i)account was (?:charged|debited) by EGP\s*$NUM.*?\bIPN\b""")
    private val ipnInFrom = Regex("""(?i)received IPN transfer of EGP\s*$NUM from (.+?) on """)
    private val ipnInHsbc = Regex("""(?i)credited with IPN inward transfer for EGP\s*$NUM.*? from (.+?) with reference""")
    private val egbankIn = Regex("""(?i)account was credited by EGP\s*$NUM.*?\bfrom\s+(.+?)\s+for details""")
    private val cardCreditedIpn = Regex("""(?i)card .*?was credited by EGP\s*$NUM.*?IPN transfer""")
    private val ipnPaymentRef = Regex("""(?i)Payment ref \S+ with EGP\s*$NUM has been debited.*?via IPN""")
    private val installmentSettle = Regex("""(?i)debited by\s*$NUM\s*EGP to settle your installments""")
    private val playStoreAr = Regex("""أتممت شراء (.+?) من (.+?) و\s*تم خصم مبلغ\s*$NUM""")
    private val installmentPaidAr = Regex("""سداد قسطك بقيمة\s*$NUM""")
    // EGBANK Arabic card / account notices
    private val purchaseAr = Regex("""تم الشراء بمبلغ\s*$AR_AMT\s*على الكارت.*?\sمن\s+(.+)""")
    private val purchaseCancelAr = Regex("""تم (?:الغاء|إلغاء) الشراء بمبلغ\s*$AR_AMT\s*على الكارت.*?\sمن\s+(.+)""")
    private val atmAr = Regex("""تم سحب\s*$AR_AMT.*?ATM""")
    private val accountDebitAr = Regex("""تم خصم مبلغ\s*$AR_AMT\s*من حساب""")
    private val installmentReceivedAr = Regex("""تم استلام قيمة القسط.*?بقيمة\s*$AR_AMT""")
    private val salaryNotice = Regex("""(?i)salary has been credited|تم (?:إيداع|ايداع|إضافة|اضافة) (?:المرتب|الراتب)""")
    // HSBC
    private val hsbcIpnOut = Regex("""(?i)debited with IPN outward transfer for EGP\s*$NUM.*? to (.+?) with reference""")
    private val hsbcIpnPurchase = Regex("""(?i)debited with IPN purchase for EGP\s*$NUM.*? from (.+?) with reference""")
    private val hsbcReversed = Regex("""(?i)reversed with IPN outward transfer for EGP\s*$NUM""")
    private val hsbcCardPurchase = Regex("""(?i)From HSBC:\s*\S+\s+(.+?)\s+Purchase from .*?EGP\s*$NUM""")
    // Vodafone Cash
    private val vfCashPay = Regex("""تم دفع مبلغ\s*$NUM\s*(?:جنية|جنيه)\s*ل\s*(\S+)""")
    private val vfCashReceived = Regex("""تم استلام مبلغ\s*$NUM\s*جنيه من رقم\s*\d+\s*؟?؛?\s*(?:المسجل بإسم\s*(.+?))?(?:\s+على رقم|\s+رصيدك|\.|$)""")
    private val vfCashIn = Regex("""تم (?:إيداع|ايداع)\s*$NUM\s*جنيه""")
    private val vfCashOut = Regex("""(?i)$NUM\s*L\.?E\.? were successfully transferred to (\d+)""")
    private val vfCashBill = Regex("""(?i)$NUM\s*LE were paid successfully to the bill of number (\d+)""")
    // Paying your own credit card
    private val cardPaid = Regex("""(?i)credit card was credited by EGP\s*$NUM""")
    private val cashback = Regex("""(?i)cashback of EGP\s*$NUM\s*credited""")
    private val cardUse = Regex(
        """(?i)(?:card|yellowcard).*?(?:has been used for|was used for|was charged by|charged with)\s*(?:EGP\s*)?$NUM"""
    )
    private val atAfter = Regex("""(?i)\bat\s+([^,]+?)(?=\s*(?:,|\.\s|\.$|\s+on\s|\s+using\s|$))""")
    private val timeLike = Regex("""^\d{1,2}:\d{2}""")
    private val atm = Regex("""(?i)\b(atm|cash withdrawal)\b|سحب نقدي""")

    // --- Generic fallbacks ------------------------------------------------------------
    private val outWords = Regex("""(?i)\b(debited|charged|used for|paid|purchase|payment of|withdrawn|sent)\b|خصم|تم سحب|تم دفع|شراء|تم تحويل مبلغ|سداد""")
    private val inWords = Regex("""(?i)\b(credited|received|deposited|refund)\b|إيداع|ايداع|استلام|تحويل وارد|تم اضافة|تم إضافة|استرداد""")

    fun parse(sms: Sms): ParseOutcome {
        val body = normalizeDigits(sms.body)
        if (ignoreRe.containsMatchIn(body)) return ParseOutcome.Ignored
        if (salaryNotice.containsMatchIn(body) && amountRe.find(body) == null) return ParseOutcome.Parsed(
            Txn(sms.id, sms.date, sms.sender, 0.0, Direction.IN, Kind.SALARY_NOTICE, "Salary", sms.body)
        )
        val amountMatch = amountRe.find(body) ?: return ParseOutcome.Ignored

        fun txn(amount: String, dir: Direction, kind: Kind, who: String?) = ParseOutcome.Parsed(
            Txn(sms.id, sms.date, sms.sender, amount.toAmount(), dir, kind, who?.cleanName(), sms.body)
        )

        /** Groups 1–2 of [AR_AMT]: amount + currency; dollars are converted to EGP. */
        fun arTxn(m: MatchResult, dir: Direction, kind: Kind, who: String?): ParseOutcome.Parsed {
            val raw = m.groupValues[1].toAmount()
            val usd = m.groupValues[2].startsWith("دولار")
            return ParseOutcome.Parsed(
                Txn(sms.id, sms.date, sms.sender, if (usd) raw * usdRate else raw, dir, kind,
                    who?.let(::merchantName), sms.body, foreign = if (usd) "USD ${fmt(raw)}" else null)
            )
        }

        ipnOutToPerson.find(body)?.let { return txn(it.groupValues[1], Direction.OUT, Kind.TRANSFER_OUT, it.groupValues[2]) }
        ipnInFrom.find(body)?.let { return txn(it.groupValues[1], Direction.IN, Kind.TRANSFER_IN, it.groupValues[2]) }
        ipnInHsbc.find(body)?.let { return txn(it.groupValues[1], Direction.IN, Kind.TRANSFER_IN, it.groupValues[2]) }
        ipnOutGeneric.find(body)?.let { return txn(it.groupValues[1], Direction.OUT, Kind.TRANSFER_OUT, "InstaPay transfer") }
        purchaseCancelAr.find(body)?.let { m ->
            return arTxn(m, Direction.IN, Kind.REVERSAL, m.groupValues[3])
        }
        purchaseAr.find(body)?.let { m -> return arTxn(m, Direction.OUT, Kind.PURCHASE, m.groupValues[3]) }
        atmAr.find(body)?.let { m -> return arTxn(m, Direction.OUT, Kind.ATM, "ATM withdrawal") }
        accountDebitAr.find(body)?.let { m ->
            val usd = m.groupValues[2].startsWith("دولار")
            return arTxn(m, Direction.OUT, Kind.ACCOUNT_DEBIT, if (usd) "USD moved or exchanged" else null)
        }
        installmentReceivedAr.find(body)?.let { m -> return arTxn(m, Direction.OUT, Kind.INSTALLMENT, "${sms.sender} installment") }
        hsbcIpnOut.find(body)?.let { return txn(it.groupValues[1], Direction.OUT, Kind.TRANSFER_OUT, personOrNull(it.groupValues[2])) }
        hsbcIpnPurchase.find(body)?.let { return txn(it.groupValues[1], Direction.OUT, Kind.PURCHASE, it.groupValues[2]) }
        hsbcReversed.find(body)?.let { return txn(it.groupValues[1], Direction.IN, Kind.REVERSAL, "Reversed InstaPay transfer") }
        hsbcCardPurchase.find(body)?.let { return txn(it.groupValues[2], Direction.OUT, Kind.PURCHASE, it.groupValues[1]) }
        vfCashOut.find(body)?.let { return txn(it.groupValues[1], Direction.OUT, Kind.TRANSFER_OUT, it.groupValues[2]) }
        vfCashBill.find(body)?.let { return txn(it.groupValues[1], Direction.OUT, Kind.PURCHASE, "Bill ${it.groupValues[2]}") }
        vfCashPay.find(body)?.let { return txn(it.groupValues[1], Direction.OUT, Kind.PURCHASE, it.groupValues[2]) }
        vfCashReceived.find(body)?.let { return txn(it.groupValues[1], Direction.IN, Kind.TRANSFER_IN, it.groupValues[2].ifBlank { null }) }
        vfCashIn.find(body)?.let { return txn(it.groupValues[1], Direction.IN, Kind.TRANSFER_IN, null) }
        cardPaid.find(body)?.let { return txn(it.groupValues[1], Direction.IN, Kind.CARD_PAYMENT, "Credit card payment") }
        egbankIn.find(body)?.let { return txn(it.groupValues[1], Direction.IN, Kind.TRANSFER_IN, it.groupValues[2].trim('*', ' ')) }
        cardCreditedIpn.find(body)?.let { return txn(it.groupValues[1], Direction.IN, Kind.TRANSFER_IN, "InstaPay top-up") }
        ipnPaymentRef.find(body)?.let { return txn(it.groupValues[1], Direction.OUT, Kind.PURCHASE, "InstaPay payment") }
        installmentSettle.find(body)?.let { return txn(it.groupValues[1], Direction.OUT, Kind.REPAYMENT, "${sms.sender} installments") }
        playStoreAr.find(body)?.let {
            val item = it.groupValues[1]
            val name = Regex("""\(([^()]+)\)\s*$""").find(item)?.groupValues?.get(1)?.substringBefore(':')
                ?: item.substringBefore(" - ")
            return txn(it.groupValues[3], Direction.OUT, Kind.PURCHASE, name.trim())
        }
        installmentPaidAr.find(body)?.let { return txn(it.groupValues[1], Direction.OUT, Kind.INSTALLMENT, "${sms.sender} installment") }
        cashback.find(body)?.let { return txn(it.groupValues[1], Direction.IN, Kind.CASHBACK, "Cashback") }
        cardUse.find(body)?.let { m ->
            val merchant = merchantAfterAt(body)
            val kind = if (atm.containsMatchIn(body)) Kind.ATM else Kind.PURCHASE
            return txn(m.groupValues[1], Direction.OUT, kind, merchant)
        }

        // Generic: a currency amount plus a clear debit/credit verb.
        if (promoRe.containsMatchIn(body)) return ParseOutcome.Ignored
        val amount = amountMatch.groupValues[1].ifEmpty { amountMatch.groupValues[2] }
        return when {
            outWords.containsMatchIn(body) -> {
                // No "at <merchant>": a biller/wallet SMS names itself as the sender (e.g. "VF Home DSL").
                val who = merchantAfterAt(body) ?: sms.sender.takeUnless { isBankSender(it) }
                if (who == null) ParseOutcome.Unparsed(sms)
                else txn(amount, Direction.OUT, if (atm.containsMatchIn(body)) Kind.ATM else Kind.PURCHASE, who)
            }
            inWords.containsMatchIn(body) -> ParseOutcome.Unparsed(sms)
            else -> ParseOutcome.Ignored
        }
    }

    private val bankSenders = setOf("egbank", "hsbc", "bank nxt", "banknxt", "banque misr", "cib", "nbe", "qnb", "aaib", "adib", "alexbank", "myfawry", "vf-cash")
    fun isBankSender(sender: String) = sender.lowercase().let { s -> bankSenders.any { s == it } || s.all { it.isDigit() } }

    /** "… at 11:32 at Sahl ," → "Sahl": skips time stamps that also follow "at". */
    private fun merchantAfterAt(body: String): String? =
        atAfter.findAll(body).map { it.groupValues[1].trim() }
            .map { if (timeLike.containsMatchIn(it)) it.split(Regex("\\s+at\\s+", RegexOption.IGNORE_CASE)).last().trim() else it }
            .firstOrNull { it.isNotBlank() && !timeLike.containsMatchIn(it) }

    fun normalizeDigits(s: String): String = buildString(s.length) {
        for (c in s) append(
            when (c) {
                in '٠'..'٩' -> '0' + (c - '٠')
                in '۰'..'۹' -> '0' + (c - '۰')
                '٫' -> '.'
                '٬' -> ','
                else -> c
            }
        )
    }

    /** EGP per US dollar, for card charges billed in dollars. Set from settings. */
    @Volatile var usdRate: Double = 54.0

    private fun fmt(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(java.util.Locale.US, v)

    /** "Uber Cairo", "APPLE.COM/BILL CORK", "GEIDEA YOU RESTAURAN GIZA 12E" → drop the trailing city. */
    private fun merchantName(raw: String): String {
        val cities = Regex("""(?i)\s+(cairo|giza|new cairo|downtown|amsterdam|cork|mountain view|london|dublin|alexandria|6th of october)\b.*$""")
        return raw.trim().replace(cities, "").ifBlank { raw.trim() }.cleanName()
    }

    /** HSBC writes the recipient as "xxx", digits or a masked name when it doesn't know it. */
    private fun personOrNull(raw: String): String? =
        raw.trim().takeIf { r -> r.count { it.isLetter() && it.lowercaseChar() != 'x' } >= 2 }

    private fun String.toAmount(): Double = replace(",", "").let { if (it.startsWith(".")) "0$it" else it }.toDoubleOrNull() ?: 0.0

    private fun String.cleanName(): String =
        trim().trimEnd('.', ',').replace(Regex("\\s+"), " ")
            .split(' ').joinToString(" ") { w ->
                if (w.any { it.isLetter() && it.code < 128 }) w.lowercase().replaceFirstChar { it.uppercase() } else w
            }
}

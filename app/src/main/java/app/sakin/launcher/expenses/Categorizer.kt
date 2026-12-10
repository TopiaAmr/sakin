package app.sakin.launcher.expenses

import android.content.Context
import app.sakin.launcher.apps.normalizeForSearch

object Categories {
    const val FOOD = "Food & Dining"
    const val GROCERIES = "Groceries"
    const val TRANSPORT = "Transport"
    const val SHOPPING = "Shopping"
    const val BILLS = "Bills & Utilities"
    const val SUBSCRIPTIONS = "Subscriptions"
    const val HEALTH = "Health"
    const val ENTERTAINMENT = "Entertainment"
    const val EDUCATION = "Education"
    const val PEOPLE = "Sent to people"
    const val CASH = "Cash"
    const val INSTALLMENTS = "Installments"
    const val OTHER = "Other"

    const val SALARY = "Salary"
    const val FROM_PEOPLE = "From people"
    const val REFUNDS = "Cashback & refunds"
    const val OTHER_INCOME = "Other income"

    const val UNCATEGORIZED = "Uncategorized"

    val expense = listOf(FOOD, GROCERIES, TRANSPORT, SHOPPING, BILLS, SUBSCRIPTIONS, HEALTH, ENTERTAINMENT,
        EDUCATION, INSTALLMENTS, PEOPLE, CASH, OTHER)
    val income = listOf(SALARY, FROM_PEOPLE, REFUNDS, OTHER_INCOME)

    /** Categories the model may pick for a merchant payment. */
    val forModel = listOf(FOOD, GROCERIES, TRANSPORT, SHOPPING, BILLS, SUBSCRIPTIONS, HEALTH, ENTERTAINMENT,
        EDUCATION, INSTALLMENTS)

    fun forStatus(status: Status) = if (status == Status.INCOME) income else expense
}

/**
 * Category lookup, most trusted first:
 *  1. what you chose for this merchant ("always file X under…"),
 *  2. built-in rules for unambiguous merchants,
 *  3. the on-device model's past answer — only stored when it was confident.
 * Anything else stays uncategorized for you to decide.
 */
class Categorizer(private val context: Context) {

    init {
        // v2: answers from the first, over-confident prompt are discarded.
        val p = context.getSharedPreferences("merchant_categories_ai", Context.MODE_PRIVATE)
        if (p.getInt("_version", 1) < 2) p.edit().clear().putInt("_version", 2).apply()
    }

    private val user = context.getSharedPreferences("merchant_categories_user", Context.MODE_PRIVATE)
    private val ai = context.getSharedPreferences("merchant_categories_ai", Context.MODE_PRIVATE)

    private val rules: List<Pair<Regex, String>> = listOf(
        "\\b(uber|indriver|indrive|careem|swvl|didi|bolt|halan)\\b|wataniya|misr petroleum|total ?energies|chillout|emarat misr|wat ind|circle k|fuel|petrol|didimobility" to Categories.TRANSPORT,
        "\\batm\\s*\\d*\\b|cash withdrawal" to Categories.CASH,
        "\\b(kfc|mcdonald'?s?|dunkin|starbucks|costa|cilantro|talabat|elmenus|breadfast|cinnabon|zooba)\\b|pizza|burger|مطعم|كشري" to Categories.FOOD,
        "carrefour|spinneys|seoudi|kazyon|gourmet|metro market|خير زمان|goodsmart|rabbit|instashop" to Categories.GROCERIES,
        "\\b(vodafone|orange|etisalat|telecom egypt)\\b|vf home|dsl|e& egypt|\\be&\\b|^bill \\d|we home|كهرباء|مياه|internet" to Categories.BILLS,
        "netflix|spotify|odoo|grok|xai|abacus|medium|scrimba|ground news|cloudflare|google cloud|name-?cheap|tp-link|chatgpt|hetzner|cloudways|windsurf|cursor|github|digitalocean|godaddy|namecheap|shahid|\\bosn\\b|apple\\.com|google one|youtube|openai|chatgpt|anthropic|claude|microsoft|adobe|icloud|watch it|anghami|expressvpn" to Categories.SUBSCRIPTIONS,
        "coursera|udemy|brilliant" to Categories.EDUCATION,
        "pharmacy|صيدلي|ezaby|العزبي|hospital|clinic|مستشفى|vezeeta" to Categories.HEALTH,
        "amazon|\\bnoon\\b|jumia|town team|homzmart|ikea|lc waikiki|defacto|b\\.tech|shein|iqos" to Categories.SHOPPING,
        "cinema|\\bvox\\b|playstation|steam|tazkarti" to Categories.ENTERTAINMENT,
        "\\b(valu|sympl|contact|souhoola|money ?fellows|mnyfellows|premiumbill|premiumcard)\\b|installment|taqseet|تقسيط|قسط" to Categories.INSTALLMENTS,
    ).map { (pattern, cat) -> Regex(pattern, RegexOption.IGNORE_CASE) to cat }

    fun key(merchant: String) = normalizeForSearch(merchant).replace(Regex("[^\\p{L}\\p{N} ]"), "").trim()

    /** Returns a category, or null = uncategorized. */
    fun categorize(txn: Txn): String? {
        val merchant = txn.counterparty
        merchant?.let { m -> user.getString(key(m), null)?.let { return it } }
        when {
            txn.kind == Kind.CASHBACK || txn.kind == Kind.REVERSAL -> return Categories.REFUNDS
            txn.kind == Kind.ATM -> return Categories.CASH
            txn.kind == Kind.INSTALLMENT || txn.kind == Kind.REPAYMENT -> return Categories.INSTALLMENTS
            txn.kind == Kind.TRANSFER_OUT && merchant != null && !merchant.contains("instapay", true) ->
                return Categories.PEOPLE
            txn.kind == Kind.TRANSFER_IN && merchant != null && !merchant.contains("instapay", true) ->
                return Categories.FROM_PEOPLE
        }
        merchant ?: return null
        rules.firstOrNull { it.first.containsMatchIn(merchant) }?.let { return it.second }
        return ai.getString(key(merchant), null)?.takeIf { it != UNSURE }
    }

    /** Payment rails, wallets and banks say nothing about what was bought — never guess these. */
    private val generic = Regex(
        """(?i)^(instapay.*|my ?fawry.*|myfawry.*|fawry|egb|hsbc.*|nbe|cib|qnb|bank.*|unknown|payment|transfer|""" +
            """google|valu|vf[- ]cash|vodafone cash|.*\\batm\\b.*|usd moved or exchanged|bill \\d+)$"""
    )

    /** "FAWRYPF*ICON M SALON I" → "ICON M SALON I": drop the card processor's prefix. */
    fun forModel(merchant: String): String? {
        val m = merchant.replace(Regex("""(?i)^(fawrypf|fawry|geideae?|paymob|sq|pos)\s*\*\s*"""), "").trim()
        if (m.length < 3 || generic.matches(m) || m.none { it.isLetter() }) return null
        return m
    }

    /** True if the model was already asked about this merchant (confident or not). */
    fun aiTried(merchant: String) = ai.contains(key(merchant))

    fun rememberUser(merchant: String, category: String) {
        user.edit().putString(key(merchant), category).apply(); bumpDataVersion(context)
    }

    fun rememberAi(merchant: String, category: String?) {
        ai.edit().putString(key(merchant), category ?: UNSURE).apply(); bumpDataVersion(context)
    }

    companion object { private const val UNSURE = "?" }
}

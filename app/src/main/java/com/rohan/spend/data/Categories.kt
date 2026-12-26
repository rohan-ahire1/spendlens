package com.rohan.spend.data

/** Where a category's money goes when we total things up. */
enum class Bucket { LIVING, FAMILY, INVESTING, MOVE, ONE_OFF, INCOME, OWN }

enum class Cat(val label: String, val bucket: Bucket) {
    GROCERIES("Groceries", Bucket.LIVING),
    FOOD_DELIVERY("Food delivery", Bucket.LIVING),
    EATING_OUT("Eating out", Bucket.LIVING),
    COMMUTE("Commute", Bucket.LIVING),
    FUEL("Fuel", Bucket.LIVING),
    SUBSCRIPTIONS("Subscriptions", Bucket.LIVING),
    SHOPPING("Shopping", Bucket.LIVING),
    BILLS("Bills", Bucket.LIVING),
    MEDICAL("Medical", Bucket.LIVING),
    MOVIES("Movies", Bucket.LIVING),
    TRAVEL("Travel", Bucket.LIVING),
    SALON("Salon", Bucket.LIVING),
    CASH("Cash", Bucket.LIVING),
    PEOPLE("People", Bucket.LIVING),
    SMALL("Small payments", Bucket.LIVING),
    FAMILY("Family", Bucket.FAMILY),
    INVESTING("Investing", Bucket.INVESTING),
    CARD_BILL("Card bill", Bucket.MOVE),
    ONE_OFF("One-off", Bucket.ONE_OFF),
    SALARY("Salary", Bucket.INCOME),
    REFUND("Refund", Bucket.INCOME),
    RECEIVED("Money in", Bucket.INCOME),
    TRANSFER("Own transfer", Bucket.OWN);

    companion object {
        val spendable = entries.filter { it.bucket != Bucket.INCOME }
    }
}

object Categorizer {
    /**
     * First match wins, so the narrow ones come first. A word that also sits inside people's names or other
     * shops' names ("ola" in Coca Cola, "metro" in Metropolis, "chai" in Chaitanya) only counts as a whole word.
     */
    private val rules: List<Pair<Regex, Cat>> = listOf(
        """cred ?club|\bcred\b|credit ?card|card ?bill|\bcc ?payment|hdfc ?bank ?digital ?cr|amazon ?pay ?credit|\bbillpay\b.*\bcard\b|\bsbi ?cards?\b""" to Cat.CARD_BILL,
        """\bmother ?dairy|\bmother'?s ?recipe""" to Cat.GROCERIES,
        """\bpapa ?john|\bbaba ?(?:da|ka|restaurant|sweets|food)|ice ?cream|\bgelato""" to Cat.EATING_OUT,
        """zepto|blinkit|grofers|bigbasket|big ?basket|instamart|\bdmart|avenue ?supermarts|jiomart|\bmore retail|reliance (?:fresh|smart)|nature.?s basket|milkbasket|country delight|super ?market|super ?mart|\bkirana|provision(?:s|al)?\b|general ?stores?|\bgrocer|\bvegetable|\bfruits?\b|dry ?fruits|\bdairy\b""" to Cat.GROCERIES,
        """swiggy|zomato|eatsure|\bbox8|faasos|eternal ?l""" to Cat.FOOD_DELIVERY,
        """petrol|\bfuels?\b|filling|indian ?oil|\biocl?\b|\bhpcl?\b|\bbpcl?\b|\bshell\b|nayara|service ?station|\bcng\b""" to Cat.FUEL,
        """\bmetro\b(?! ?(?:mall|path|shoes|brand|cash))|metro ?rail|\buber|\bola\b|olacabs|\brapido|irctc|indian ?railway|\brailways?\b|\buts\b|redbus|fastag|\bparking|namma ?yatri|blusmart|\bpmpml|\bmsrtc|\btoll\b|\bcabs?\b|\bauto ?rickshaw""" to Cat.COMMUTE,
        """makemytrip|goibibo|\bindigo\b|interglobe|air ?india|\bakasa|vistara|spicejet|\boyo\b|oyo ?rooms|airbnb|cleartrip|\bixigo|easemytrip|booking\.com|\bagoda|\bhostel|\btravels?\b|\bresorts?\b""" to Cat.TRAVEL,
        """cafe|café|coffee|restaurant|\bresto|\bhotel|baker[ys]|bakers|starbucks|mcdonald|\bdomino|\bkfc\b|pizza|burger|\bchai\b|\bchai ?(?:point|sutta|wal)|chaayos|\btea\b|\bdhaba|\bbar\b|\bbrew|biryani|kitchen|\bfoods?\b|\bsweets?\b|\bjuice|\bchicken|\bsnacks?\b|\bcaterers?\b|\bmess\b|\btiffin|\bmisal|\bmithai|\bcakes?\b|\bchikki|hospitalit|\bvada ?pav|\bidli|\bdosa|\bshawarma|\bmomos?\b""" to Cat.EATING_OUT,
        """google ?(?:play|cloud|one|workspace|storage)|netflix|spotify|youtube|prime ?video|amazon ?prime|hotstar|jiocinema|apple\.com|apple ?services|itunes|\bmeta\b|facebook|openai|chatgpt|anthropic|\bclaude\b|\bnotion\b|github|linkedin|sonyliv|\bzee5|audible|icloud|\bfigma\b|\bcanva\b|\bcursor\b|vercel|cloudflare|hostinger|godaddy|namecheap|digitalocean|jetbrains|\badobe\b|\bmicrosoft""" to Cat.SUBSCRIPTIONS,
        """electricity|bescom|msedcl|mahadiscom|\btata ?power|\badani|\bgas\b|\bmahanagar|\bmngl\b|broadband|fibernet|\bact ?fiber|airtel|\b(?:my)?jio|vodafone|\bvi\b|\btata ?play|recharge|bill ?desk|insurance|\blic\b|\brent\b|\bnobroker|\bmaintenance\b|\bincome ?tax|\bcbdt|\bpassport ?seva""" to Cat.BILLS,
        """\bpharm|pharmacy|\bchemist|apollo|medplus|\bhospitals?\b|clinic|\b1mg|\btata ?1mg|netmeds|diagnostic|\blabs?\b|\bdental|\bdentist|\bdoctor|\bdr\b|\bhealth|healthcare|\bmedicals?\b|\bmedicos?\b|generic ?medi|metropolis|\bpathology""" to Cat.MEDICAL,
        """\bamazon|flipkart|myntra|\bajio|nykaa|meesho|\bcroma\b|decathlon|\bikea\b|reliance (?:digital|trends|retail)|tata ?cliq|uniqlo|\bzara\b|h&m\b|lenskart|\bzudio|\bwestside|\bpantaloons|vijay ?sales|\bgarments?\b|\bfootwear|\bcollections?\b|\bboutique|\bjewell|\btextiles?|\bcloth|\bvastr|\bsarees?|\bdesigners?\b|\bmax ?retail|\btrends\b|\bnovelty|\belectronics?\b|\bmobiles?\b""" to Cat.SHOPPING,
        """\bpvr|\binox|bookmyshow|cinepolis|\bcinemas?\b|\bdistrict\b""" to Cat.MOVIES,
        """\bsalon|\bbarber|haircut|\bhair\b|\bspa\b|\blooks\b|\bnaturals\b|urban ?company|\bparlou?r""" to Cat.SALON,
        """zerodha|\bgroww|upstox|angel ?one|\bkuvera|\bcoin\b|mutual ?fund|\bmf\b|\bnps\b|\bppf\b|indmoney|smallcase|\bdhan\b|\biccl\b|clearing ?corp|\bbroking|\bstock ?brok|securities""" to Cat.INVESTING,
    ).map { (p, c) -> Regex(p, RegexOption.IGNORE_CASE) to c }

    /** Only when it's the whole name, near enough: "Papa" is family, "Maa Arbuda Novelty" is a shop. */
    private val family = Regex("""^(?:my )?(?:mom|mother|maa|mummy|papa|dad|father|aai|baba)$""", RegexOption.IGNORE_CASE)
    private val salaryRe = Regex("""salary|\bsal\b|payroll""", RegexOption.IGNORE_CASE)
    private val refundRe = Regex("""refund|reversed|reversal|cashback""", RegexOption.IGNORE_CASE)
    private val neftRe = Regex("NEFT", RegexOption.IGNORE_CASE)

    fun auto(t: Txn): Cat {
        if (!t.debit) {
            return when {
                refundRe.containsMatchIn(t.body) -> Cat.REFUND
                salaryRe.containsMatchIn(t.body) -> Cat.SALARY
                // Big NEFT credits from a company are almost always salary.
                neftRe.containsMatchIn(t.body) && t.amount >= 25_000_00 -> Cat.SALARY
                else -> Cat.RECEIVED
            }
        }
        if (t.channel == Channel.ATM) return Cat.CASH
        byName(t)?.let { return it }
        return if (t.amount >= 1_000_00) Cat.PEOPLE else Cat.SMALL
    }

    /** What the payee's name says it is, or null when the name tells us nothing and the size is all there is to go on. */
    fun byName(t: Txn): Cat? {
        if (family.containsMatchIn(t.payee)) return Cat.FAMILY
        val hay = t.payee + " " + t.payeeKey
        return rules.firstOrNull { it.first.containsMatchIn(hay) }?.second
    }
}

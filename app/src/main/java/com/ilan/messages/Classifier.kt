package com.ilan.messages

object Otp {
    private val keywords = listOf(
        "קוד", "סיסמ", "אימות", "אישור כניסה", "סיסמה חד", "code", "otp", "pin", "verification",
        "passcode", "password", "one-time", "מספר זיהוי", "לאימות", "להתחברות", "כניסה"
    )
    // a code is not next to * (star numbers like *2638 are phone numbers); a full stop or comma after a code is fine
    private val codeRe = Regex("(?<![A-Za-z\\d/:₪$@*-]|\\d[.,])(\\d{3}[- ]\\d{3}|[A-Za-z]{0,4}\\d{4,8}[A-Za-z]{0,4})(?![A-Za-z\\d/:%₪$@*]|[.,]\\d)")
    private val gRe = Regex("\\b[A-Z]{1,3}-(\\d{4,8})\\b")
    // words that mean the number right after them is a phone number, not a code
    private val phoneWords = listOf("טלפון", "לטלפון", "חייג", "חיוג", "התקשר", "מוקד", "שירות לקוחות", "phone", "call", "tel")

    /** Returns a one-time code found in the message, or null. */
    fun find(body: String?): String? {
        if (body.isNullOrBlank()) return null
        val low = body.lowercase()
        gRe.find(body)?.let { return it.groupValues[1] }
        // every place a keyword appears (start, end)
        val kws = keywords.flatMap { k -> Regex(Regex.escape(k)).findAll(low).map { it.range.first to it.range.last + 1 }.toList() }
        if (kws.isEmpty()) return null
        val matches = codeRe.findAll(body).filter { m ->
            val v = m.value.replace("-", "").replace(" ", "")
            val digits = v.filter { it.isDigit() }
            val before = low.substring(maxOf(0, m.range.first - 18), m.range.first)
            // skip years, phone numbers and numbers right after "call/phone"
            !(v == digits && digits.length == 4 && digits.startsWith("20") && digits.toInt() in 2000..2099) &&
                !(digits.startsWith("05") && digits.length >= 9) && !(digits.startsWith("0") && digits.length >= 9) &&
                !(digits.startsWith("972") && digits.length >= 11) &&
                phoneWords.none { before.contains(it) } && !before.trimEnd().endsWith("*")
        }.toList()
        if (matches.isEmpty()) return null
        // the code usually comes right AFTER a keyword ("קוד האימות הינו 12345"); numbers before a keyword score worse
        fun score(m: MatchResult): Int = kws.minOf { (ks, ke) ->
            if (m.range.first >= ke) m.range.first - ke else (ks - m.range.last) * 3 + 60
        }
        val best = matches.minByOrNull { score(it) } ?: return null
        return best.value.replace("-", "").replace(" ", "")
    }
}

object Classifier {
    private val promoWords = listOf(
        "להסרה", "הסרה", "להסיר", "הסר ", "לביטול קבלת", "מבצע", "הנחה", "קופון", "הטבה", "% ", "%!",
        "unsubscribe", "sale", "stop to", "השב הסר", "*הסר", "חגיגת", "מחירים", "קולקציה", "רק היום", "בלעדי"
    )
    private val spamWords = listOf(
        "זכית", "זכייה", "פרס", "הלוואה", "אשראי מיידי", "חבילתך", "החבילה שלך", "עוכבה", "מכס",
        "לחץ כאן", "לחצו כאן", "השקעה", "קריפטו", "ביטקוין", "בינארי", "חוב פתוח", "חשבונך נחסם",
        "עדכן את פרטי", "you won", "claim your", "bit.ly", "tinyurl", "cutt.ly"
    )
    private val linkRe = Regex("(https?://|www\\.|\\b[a-z0-9-]+\\.(co\\.il|com|ly|link|info|xyz|top|site|io)\\b)", RegexOption.IGNORE_CASE)

    fun norm(a: String): String {
        if (a.any { it.isLetter() }) return a.trim().lowercase()
        val d = a.filter { it.isDigit() }
        return if (d.startsWith("972")) "0" + d.substring(3) else d
    }

    fun isAlphaSender(a: String) = a.any { it.isLetter() }
    fun isShortCode(a: String) = !isAlphaSender(a) && a.filter { it.isDigit() }.length in 3..6

    /**
     * @param body the latest incoming text (null if there are only outgoing messages)
     * @param hasOutgoing true if I ever replied in this conversation
     */
    fun classify(address: String, body: String?, isContact: Boolean, hasOutgoing: Boolean): Category {
        Store.overrides[norm(address)]?.let { return it }
        if (ContactsBridge.isSpam(address)) return Category.SPAM     // marked as spam in "אנשי הקשר שלי"
        if (isContact || hasOutgoing) return Category.PERSONAL
        val text = body ?: return Category.PERSONAL
        val low = text.lowercase()
        if (Otp.find(text) != null) return Category.CODE
        val link = linkRe.containsMatchIn(text)
        if (spamWords.any { low.contains(it) } && (link || !isAlphaSender(address))) {
            // a known company name sending a link is usually promo, an unknown phone number is spam
            return if (isAlphaSender(address)) Category.PROMO else Category.SPAM
        }
        if (isAlphaSender(address) || isShortCode(address)) {
            return if (promoWords.any { low.contains(it) } || link) Category.PROMO else Category.PERSONAL
        }
        if (promoWords.any { low.contains(it) }) return Category.PROMO
        if (link) return Category.SPAM   // unknown private number + link, no reply from me
        return Category.PERSONAL
    }
}

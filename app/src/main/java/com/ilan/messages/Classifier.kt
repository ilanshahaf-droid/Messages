package com.ilan.messages

object Otp {
    private val keywords = listOf(
        "קוד", "סיסמ", "אימות", "אישור כניסה", "סיסמה חד", "code", "otp", "pin", "verification",
        "passcode", "password", "one-time", "מספר זיהוי", "לאימות", "להתחברות", "כניסה"
    )
    private val codeRe = Regex("(?<![A-Za-z\\d/.:,₪$@-])(\\d{3}[- ]\\d{3}|[A-Za-z]{0,4}\\d{4,8}[A-Za-z]{0,4})(?![A-Za-z\\d/.:,%₪$@])")
    private val gRe = Regex("\\b[A-Z]{1,3}-(\\d{4,8})\\b")

    /** Returns a one-time code found in the message, or null. */
    fun find(body: String?): String? {
        if (body.isNullOrBlank()) return null
        val low = body.lowercase()
        gRe.find(body)?.let { return it.groupValues[1] }
        if (keywords.none { low.contains(it) }) return null
        // prefer the number closest to a keyword
        val kwPos = keywords.mapNotNull { k -> low.indexOf(k).takeIf { it >= 0 } }
        val matches = codeRe.findAll(body).filter { m ->
            val v = m.value.replace("-", "").replace(" ", "")
            val digits = v.filter { it.isDigit() }
            // skip things that look like years or phone numbers
            !(v == digits && digits.length == 4 && digits.startsWith("20") && digits.toInt() in 2000..2099) &&
                !(digits.startsWith("05") && digits.length >= 9) && !(digits.startsWith("972") && digits.length >= 11)
        }.toList()
        if (matches.isEmpty()) return null
        val best = matches.minByOrNull { m -> kwPos.minOf { kotlin.math.abs(it - m.range.first) } } ?: return null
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

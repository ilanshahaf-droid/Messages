package com.ilan.messages

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import java.util.Calendar

/**
 * Search inside a conversation: by words, or by a date
 * ("24/12", "24.12.2019", "דצמבר", "24 בדצמבר 2019", "היום", "אתמול").
 */
object ChatSearch {
    private val months = listOf("ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר")
    private val numDate = Regex("^(\\d{1,2})[./-](\\d{1,2})(?:[./-](\\d{2,4}))?$")
    private val yearOnly = Regex("^(19|20)\\d{2}$")

    /** Day/month/year filter; any field may be null (= any). month is 1..12. */
    data class DateQ(val day: Int?, val month: Int?, val year: Int?)

    fun parseDate(q0: String): DateQ? {
        val q = q0.trim()
        if (q.isEmpty()) return null
        val now = Calendar.getInstance()
        if (q == "היום") return DateQ(now.get(Calendar.DAY_OF_MONTH), now.get(Calendar.MONTH) + 1, now.get(Calendar.YEAR))
        if (q == "אתמול") { now.add(Calendar.DAY_OF_YEAR, -1); return DateQ(now.get(Calendar.DAY_OF_MONTH), now.get(Calendar.MONTH) + 1, now.get(Calendar.YEAR)) }
        numDate.matchEntire(q)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
            var y = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()
            if (y != null && y < 100) y += 2000
            if (d in 1..31 && mo in 1..12) return DateQ(d, mo, y)
        }
        if (yearOnly.matches(q)) return DateQ(null, null, q.toInt())
        // "24 בדצמבר 2019", "דצמבר 2019", "בדצמבר"
        val words = q.replace(",", " ").split(Regex("\\s+")).filter { it.isNotEmpty() }
        var day: Int? = null; var month: Int? = null; var year: Int? = null
        for (w in words) {
            val bare = w.removePrefix("ב")
            val mi = months.indexOfFirst { it == w || it == bare }
            when {
                mi >= 0 -> month = mi + 1
                w.toIntOrNull()?.let { it in 1..31 } == true && day == null && month == null -> day = w.toInt()
                yearOnly.matches(w) -> year = w.toInt()
                else -> return null
            }
        }
        return if (month != null) DateQ(day, month, year) else null
    }

    fun matchesDate(t: Long, d: DateQ): Boolean {
        val c = Calendar.getInstance().apply { timeInMillis = t }
        return (d.day == null || c.get(Calendar.DAY_OF_MONTH) == d.day) &&
            (d.month == null || c.get(Calendar.MONTH) + 1 == d.month) &&
            (d.year == null || c.get(Calendar.YEAR) == d.year)
    }

    fun matches(m: Msg, q: String, date: DateQ?): Boolean {
        if (date != null) return matchesDate(m.date, date)
        val ql = q.trim().lowercase()
        if (ql.isEmpty()) return false
        return m.body.lowercase().contains(ql) || m.parts.any { it.name?.lowercase()?.contains(ql) == true }
    }

    /** Text with every occurrence of [q] highlighted. */
    fun highlight(text: String, q: String?, color: Color): AnnotatedString {
        val ql = q?.trim()?.lowercase()
        if (ql.isNullOrEmpty()) return AnnotatedString(text)
        val low = text.lowercase()
        return buildAnnotatedString {
            var i = 0
            while (i < text.length) {
                val j = low.indexOf(ql, i)
                if (j < 0) { append(text.substring(i)); break }
                append(text.substring(i, j))
                pushStyle(SpanStyle(background = color, fontWeight = FontWeight.SemiBold))
                append(text.substring(j, j + ql.length)); pop()
                i = j + ql.length
            }
        }
    }
}

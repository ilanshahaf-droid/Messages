package com.ilan.messages

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextDecoration

/** Makes links in a message tappable: web addresses (with or without https://), e-mail addresses and phone numbers */
object Links {
    private const val TLD = "(?:co\\.il|org\\.il|net\\.il|gov\\.il|ac\\.il|muni\\.il|k12\\.il|com|net|org|il|io|ly|li|me|app|info|biz|co|tv|us|uk|de|fr|eu|ai|link|site|online|shop|store|page|to|gl|gle|ms|cc)"
    private val re = Regex(
        "(?<url>(?:https?://|www\\.)[^\\s<>\"]+|(?<![@\\w.-])(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+$TLD(?![a-z0-9-])(?:[/?#][^\\s<>\"]*)?)" +
            "|(?<mail>[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+)" +
            "|(?<tel>(?<![\\d+])(?:\\+972[-\\s]?|0)(?:[2-9]\\d?)[-\\s]?\\d{3}[-\\s]?\\d{3,4}(?!\\d)|(?<!\\d)\\*\\d{3,4}(?!\\d))",
        RegexOption.IGNORE_CASE)
    private const val TRAIL = ".,;:!?)]}'\"״׳…"

    fun apply(text: AnnotatedString, color: Color): AnnotatedString {
        val s = text.text
        if (s.length < 4) return text
        val matches = re.findAll(s).toList()
        if (matches.isEmpty()) return text
        val style = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
        return AnnotatedString.Builder(text).apply {
            for (m in matches) {
                var start = m.range.first; var end = m.range.last + 1
                while (end > start && s[end - 1] in TRAIL) end--          // "…/CDrlC." -> the period isn't part of the link
                if (end - start < 4) continue
                val raw = s.substring(start, end)
                val url = when {
                    m.groups["mail"] != null -> "mailto:$raw"
                    m.groups["tel"] != null -> "tel:" + raw.filter { it.isDigit() || it == '+' || it == '*' }
                    raw.startsWith("http", true) -> raw
                    else -> "https://$raw"
                }
                addLink(LinkAnnotation.Url(url, style), start, end)
            }
        }.toAnnotatedString()
    }
}

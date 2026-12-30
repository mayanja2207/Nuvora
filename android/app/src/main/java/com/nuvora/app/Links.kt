package com.nuvora.app

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit

private val linkPattern = Regex("""(https?://|www\.)[^\s<>"]+""", RegexOption.IGNORE_CASE)

/** Message text with web links underlined and tappable. */
@Composable
fun LinkedText(text: String, color: Color, fontSize: TextUnit, lineHeight: TextUnit) {
    val styled = remember(text) {
        buildAnnotatedString {
            append(text)
            val style = TextLinkStyles(SpanStyle(color = Color(0xFF7FE3FF), fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline))
            linkPattern.findAll(text).forEach { match ->
                val shown = match.value.trimEnd('.', ',', ')', '!', '?', ';', ':')
                val url = if (shown.startsWith("www.", ignoreCase = true)) "https://$shown" else shown
                val end = match.range.first + shown.length
                if (url.contains("/join/")) addLink(LinkAnnotation.Clickable("join", style) { JoinLink.from(url) }, match.range.first, end)
                else addLink(LinkAnnotation.Url(url, style), match.range.first, end)
            }
        }
    }
    Text(styled, color = color, fontSize = fontSize, lineHeight = lineHeight)
}

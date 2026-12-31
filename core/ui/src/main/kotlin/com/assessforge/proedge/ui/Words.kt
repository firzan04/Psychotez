package com.assessforge.proedge.ui

import android.graphics.Typeface
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import java.util.Locale

private val PLACE = Regex("%(?:(\\d+)\\$)?(,?[.\\d]*[sdf])|%%")

/**
 * A text of the app with its slanted and bold words. Indonesian texts mark foreign words with <i>, which the normal
 * way of reading a text would lose.
 */
@Composable
fun tr(@StringRes id: Int, vararg values: Any): AnnotatedString {
    val resources = LocalResources.current; val locale = LocalConfiguration.current.locales[0]
    return remember(id, locale, *values) { styled(resources.getText(id), locale, values) }
}

@Composable
fun trCount(@PluralsRes id: Int, count: Int, vararg values: Any = arrayOf(count)): AnnotatedString {
    val resources = LocalResources.current; val locale = LocalConfiguration.current.locales[0]
    return remember(id, count, locale, *values) { styled(resources.getQuantityText(id, count), locale, values) }
}

private fun styled(text: CharSequence, locale: Locale, values: Array<out Any>): AnnotatedString = buildAnnotatedString {
    val marks = (text as? Spanned)?.let { s -> s.getSpans(0, s.length, StyleSpan::class.java).map { Triple(s.getSpanStart(it), s.getSpanEnd(it), it.style) } }.orEmpty()
    val moved = IntArray(text.length + 1); var from = 0; var next = 0
    fun copy(to: Int) { while (from < to) { moved[from] = length; append(text[from]); from++ } }
    if (values.isNotEmpty()) for (place in PLACE.findAll(text)) {
        copy(place.range.first)
        for (i in place.range) moved[i] = length
        append(if (place.value == "%%") "%" else String.format(locale, "%" + place.groupValues[2], values[place.groupValues[1].toIntOrNull()?.minus(1) ?: next++]))
        from = place.range.last + 1
    }
    copy(text.length)
    moved[text.length] = length
    for ((start, end, style) in marks) addStyle(
        SpanStyle(fontStyle = if (style and Typeface.ITALIC != 0) FontStyle.Italic else null, fontWeight = if (style and Typeface.BOLD != 0) FontWeight.Bold else null), moved[start], moved[end],
    )
}

/** Shows a plain or a styled text. */
@Composable
fun Words(text: CharSequence, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current, align: TextAlign? = null, weight: FontWeight? = null, maxLines: Int = Int.MAX_VALUE) =
    Text(text as? AnnotatedString ?: AnnotatedString(text.toString()), modifier, color = color, style = style, textAlign = align, fontWeight = weight, maxLines = maxLines)

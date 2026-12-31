package com.assessforge.proedge.feature.library

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/** The search puts found words in square brackets. Shows them in bold instead. */
internal fun marked(snippet: String): AnnotatedString = buildAnnotatedString {
    for ((i, part) in snippet.replace('\n', ' ').split('[').withIndex()) {
        if (i == 0) { append(part); continue }
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part.substringBefore(']')) }
        append(part.substringAfter(']', ""))
    }
}

package com.assessforge.proedge.feature.practice

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import id.psychotez.content.model.Lang

/** The language of the app at this moment. */
@Composable
internal fun langOf(): Lang = if (LocalConfiguration.current.locales[0].language in setOf("in", "id")) Lang.ID else Lang.EN

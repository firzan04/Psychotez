package com.assessforge.proedge.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/** The card that saves one run as files. The app puts it here, so that a page with a result does not need to know where it comes from. */
val LocalRunFiles = staticCompositionLocalOf<(@Composable (runId: String) -> Unit)?> { null }

@Composable
fun SaveRun(runId: String) { LocalRunFiles.current?.invoke(runId) }

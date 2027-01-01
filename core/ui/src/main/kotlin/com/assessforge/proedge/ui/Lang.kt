package com.assessforge.proedge.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import id.psychotez.content.model.Lang

/** The language of the app, for texts that come from data instead of strings.xml. */
@Composable
fun langOf(): Lang = if (LocalConfiguration.current.locales[0].language in setOf("in", "id")) Lang.ID else Lang.EN

/** What a kind of question is called, by its id. The app fills this from its catalogue. */
class SkillName(val id: String, val en: String)
val LocalSkills = staticCompositionLocalOf<Map<String, SkillName>> { emptyMap() }

@Composable
fun skillLabel(skill: String): String = LocalSkills.current[skill]?.let { if (langOf() == Lang.ID) it.id else it.en } ?: skill

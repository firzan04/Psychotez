package com.assessforge.proedge.core.session

import android.content.Context
import id.psychotez.code.CodeFile
import id.psychotez.code.CodeTask
import id.psychotez.forms.FormSystem
import id.psychotez.forms.FormsFile
import id.psychotez.pack.Dialogue
import id.psychotez.pack.DialogueFile
import id.psychotez.pack.Pack
import id.psychotez.pack.PackFile
import id.psychotez.pack.PackJson
import kotlinx.serialization.KSerializer

/** Formats, dialogues, code tasks and forms that come with the app. All of them were written for it. */
class PracticeContent internal constructor(private val read: (String) -> String) {
    constructor(context: Context) : this({ name -> context.assets.open("practice/$name.json").bufferedReader().use { it.readText() } })

    private fun <T> load(name: String, serializer: KSerializer<T>) = PackJson.decodeFromString(serializer, read(name))
    val packs: List<Pack> by lazy { load("packs", PackFile.serializer()).packs }
    val dialogues: List<Dialogue> by lazy { load("listening", DialogueFile.serializer()).dialogues }
    val codeTasks: List<CodeTask> by lazy { load("code", CodeFile.serializer()).tasks }
    val forms: List<FormSystem> by lazy { load("forms", FormsFile.serializer()).systems }

    fun pack(id: String) = packs.find { it.id == id }
}

package com.assessforge.proedge.feature.practice.forms

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.pack.PackJson
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** Forms that the user chose to keep, one for each system. Everything else typed into a form is forgotten. */
@Singleton
class FormDrafts @Inject constructor(@ApplicationContext context: Context) {
    private val folder = File(context.filesDir, "forms"); private val shape = MapSerializer(String.serializer(), String.serializer())
    private fun file(id: String) = File(folder, "$id.json")
    suspend fun saved(): Set<String> = withContext(Dispatchers.IO) { folder.listFiles().orEmpty().filter { it.extension == "json" }.map { it.nameWithoutExtension }.toSet() }
    suspend fun read(id: String): Map<String, String>? = withContext(Dispatchers.IO) { runCatching { PackJson.decodeFromString(shape, file(id).readText()) }.getOrNull() }
    suspend fun keep(id: String, values: Map<String, String>): Unit = withContext(Dispatchers.IO) { folder.mkdirs(); val next = File(folder, "$id.part"); next.writeText(PackJson.encodeToString(shape, values)); check(next.renameTo(file(id))) { "form not saved" } }
    suspend fun forget(id: String) { withContext(Dispatchers.IO) { file(id).delete() } }
}

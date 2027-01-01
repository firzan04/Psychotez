package com.assessforge.proedge

import android.app.Application
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.useReaderConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.database.DeviceDatabase
import id.psychotez.progress.ProgressDatabase
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** An update of the app must keep what was practised before it. Every older form of the file is made from its saved description and opened. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class UpgradeTest {
    private fun schemas(name: String) = File("../core/database/schemas/$name").listFiles()!!.sortedBy { it.nameWithoutExtension.toInt() }
    private fun SQLiteConnection.build(schema: JsonObject) {
        val db = schema.getValue("database").jsonObject
        for (e in db.getValue("entities").jsonArray.map { it.jsonObject }) { val name = e.getValue("tableName").jsonPrimitive.content; for (sql in listOf(e.getValue("createSql")) + e["indices"]?.jsonArray.orEmpty().map { it.jsonObject.getValue("createSql") }) execSQL(sql.jsonPrimitive.content.replace("\${TABLE_NAME}", name)) }
        for (sql in db.getValue("setupQueries").jsonArray) execSQL(sql.jsonPrimitive.content); execSQL("PRAGMA user_version = ${db.getValue("version").jsonPrimitive.content}")
    }

    @Test fun everyOlderFile() = runBlocking {
        open<ProgressDatabase>("id.psychotez.progress.ProgressDatabase", atLeast = 6) { assertTrue(it.personality().attempts().first().isEmpty()) }
        open<DeviceDatabase>("com.assessforge.proedge.core.database.DeviceDatabase", atLeast = 3) { assertTrue(it.assetPacks().all().isEmpty() && it.ai().refs().isEmpty()) }
    }
    private suspend inline fun <reified D : RoomDatabase> open(name: String, atLeast: Int, look: suspend (D) -> Unit) {
        val files = schemas(name); val last = files.last().nameWithoutExtension.toInt(); assertTrue("$files", files.size >= atLeast)
        for (schema in files) {
            val file = ApplicationProvider.getApplicationContext<Application>().getDatabasePath("old-${schema.nameWithoutExtension}-${D::class.simpleName}.db").also { it.parentFile!!.mkdirs() }
            BundledSQLiteDriver().open(file.path).let { c -> c.build(Json.parseToJsonElement(schema.readText()).jsonObject); c.close() }
            val db = Room.databaseBuilder<D>(ApplicationProvider.getApplicationContext(), file.path).setDriver(BundledSQLiteDriver()).build()
            assertEquals("${schema.name} of $name", last, db.useReaderConnection { it.usePrepared("PRAGMA user_version") { s -> s.step(); s.getLong(0).toInt() } }); look(db); db.close()
        }
    }
}

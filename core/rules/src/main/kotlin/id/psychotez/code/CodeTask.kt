package id.psychotez.code

import id.psychotez.pack.Both
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

@Serializable enum class CodeKind { SQL, JS, TRACE, ORDER }
@Serializable data class CodeTest(val `in`: List<JsonElement>, val out: JsonElement, val hidden: Boolean = false)
/** @property make a program that builds the large input */
@Serializable data class SpeedTest(val make: String, val ms: Int)
/** One place in a trace: what stands in [label] at that moment. */
@Serializable data class TraceField(val label: String, val value: String)

/** One task of the code list. Every task is written for this app. */
@Serializable data class CodeTask(
    val id: String, val kind: CodeKind, val level: Int, val seconds: Int, val title: Both, val prompt: Both,
    /** SQL: tables and rows. [other] is a second set of rows, so that a query with the answer typed in fails. */
    val setup: List<String> = emptyList(), val other: List<String> = emptyList(), val reference: String? = null, val ordered: Boolean = false,
    /** JavaScript */
    val entry: String? = null, val starter: String? = null, val solution: String? = null, val tests: List<CodeTest> = emptyList(), val speedTest: SpeedTest? = null,
    /** Reading: the program and its language */
    val language: String? = null, val code: String? = null, val fields: List<TraceField> = emptyList(),
    /** Order: the lines from the first to the last. [accepted] lists other orders that also work, by the number of the line. */
    val lines: List<String> = emptyList(), val accepted: List<List<Int>> = emptyList(),
    val why: Both? = null,
)
@Serializable data class CodeFile(val v: Int, val tasks: List<CodeTask>)

/** The script around the user's function. Test values go in as JSON, never as part of the program. */
object JsHarness {
    private const val SAME = "const same=(a,b)=>{if(typeof a==='number'&&typeof b==='number')return a===b||Math.abs(a-b)<=1e-9;if(a===b)return true;if(a===null||b===null||typeof a!=='object'||typeof b!=='object')return false;if(Array.isArray(a)!==Array.isArray(b))return false;const k=Object.keys(a);return k.length===Object.keys(b).length&&k.every(x=>same(a[x],b[x]));};"

    /** Runs one test. The answer is JSON: `ok`, and in `got` what came out. */
    fun one(program: String, entry: String, test: CodeTest): String {
        val data = JsonPrimitive(Json.encodeToString(CodeTest.serializer(), test)).toString()     // a string in JSON is a string in JavaScript too
        return "$program\n;(()=>{$SAME const t=JSON.parse($data);const got=$entry(...t.in);return JSON.stringify({ok:same(got===undefined?null:got,t.out),got:String(JSON.stringify(got)).slice(0,200)});})()"
    }

    /** Measures one call with a large input, in milliseconds. */
    fun speed(program: String, entry: String, make: String): String = "$program\n;(()=>{const a=$make;const from=Date.now();$entry(a);return String(Date.now()-from);})()"
}

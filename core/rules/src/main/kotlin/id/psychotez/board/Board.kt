package id.psychotez.board

import id.psychotez.content.model.ContentJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement

/**
 * A task that needs its own drawing: a cube net, a schedule, a board with blocks. The task and what the user has done
 * are both data, so they can be saved after every touch, opened after a restart and scored again years later.
 */
abstract class Board<T : Any, S : Any>(val kind: String, private val tasks: KSerializer<T>, private val states: KSerializer<S>) {
    abstract fun start(task: T): S
    /** Whether the main button works. */
    abstract fun isDone(task: T, state: S): Boolean
    /** From 0 to 1. */
    abstract fun points(task: T, state: S): Double
    /** A right answer to show in the review. */
    abstract fun solution(task: T): S?

    fun readTask(json: JsonElement): T = ContentJson.decodeFromJsonElement(tasks, json)
    fun read(json: JsonElement): S = ContentJson.decodeFromJsonElement(states, json)
    fun write(state: S): JsonElement = ContentJson.encodeToJsonElement(states, state)
    fun writeTask(task: T): JsonElement = ContentJson.encodeToJsonElement(tasks, task)
    fun isComplete(task: JsonElement, state: JsonElement) = isDone(readTask(task), read(state))
    fun score(task: JsonElement, state: JsonElement) = points(readTask(task), read(state))
}

object Boards {
    val all: Map<String, Board<*, *>> = listOf<Board<*, *>>(
        TilesBoard, HolesBoard, SheetsBoard, PairsBoard, FaceBoard, CubeBoard,
        ChartBoard, ScheduleBoard, ChainBoard, RoutingBoard, LoopBoard,
        SymbolsBoard, DigitBoard, DotsBoard, MotionBoard, CodeBoard,
    ).associateBy { it.kind }

    fun of(kind: String): Board<*, *> = all.getValue(kind)
}

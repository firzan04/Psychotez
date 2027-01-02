package id.psychotez.interview

import kotlin.math.max
import kotlin.math.min

/** A face in the picture. Every number is a share of the picture, from 0 to 1, as the person sees it in the mirror. */
data class FaceBox(val left: Float, val top: Float, val right: Float, val bottom: Float) { val width get() = right - left; val x get() = (left + right) / 2; val y get() = (top + bottom) / 2 }
enum class FaceHint { NOBODY, TOO_MANY, CLOSER, FURTHER, LEFT, RIGHT, UP, DOWN, GOOD }
/** Where to move. LEFT means: the person moves to the left side of the picture. */
fun faceHint(faces: List<FaceBox>): FaceHint = when {
    faces.isEmpty() -> FaceHint.NOBODY; faces.size > 1 -> FaceHint.TOO_MANY
    else -> faces[0].let { f -> when { f.width < 0.20f -> FaceHint.CLOSER; f.width > 0.75f -> FaceHint.FURTHER; f.x > 0.65f -> FaceHint.LEFT; f.x < 0.35f -> FaceHint.RIGHT; f.y > 0.65f -> FaceHint.UP; f.y < 0.25f -> FaceHint.DOWN; else -> FaceHint.GOOD } }
}
/**
 * From the place on the sensor to the place in the mirror. The sensor lies on its side, and the picture uses only the middle of it.
 *
 * @param rotation how far the sensor's picture must be turned to the right to stand upright
 * @param sensorRatio width to height of the sensor. @param pictureRatio the same for the part that becomes the picture
 */
fun faceInPicture(left: Float, top: Float, right: Float, bottom: Float, rotation: Int, sensorRatio: Float, pictureRatio: Float): FaceBox {
    val wide = min(1f, pictureRatio / sensorRatio); val high = min(1f, sensorRatio / pictureRatio)
    fun crop(v: Float, part: Float) = ((v - 0.5f) / part + 0.5f).coerceIn(0f, 1f)
    fun turn(x: Float, y: Float) = when (rotation % 360) { 90 -> 1 - y to x; 180 -> 1 - x to 1 - y; 270 -> y to 1 - x; else -> x to y }
    val (ax, ay) = turn(crop(left, wide), crop(top, high)); val (bx, by) = turn(crop(right, wide), crop(bottom, high)); val x = 1 - ax; val z = 1 - bx // the mirror
    return FaceBox(min(x, z), min(ay, by), max(x, z), max(ay, by))
}
enum class LightHint { DARK, BRIGHT, BEHIND, GOOD }
/** @param middle brightness of the middle of the picture, 0 to 255. @param rest brightness around it */
fun lightHint(middle: Float, rest: Float): LightHint = when { middle < 55 -> LightHint.DARK; middle > 200 -> LightHint.BRIGHT; middle < 0.6f * rest -> LightHint.BEHIND; else -> LightHint.GOOD }
const val NOISE_LIMIT_DB = -38f
fun quietEnough(noiseDb: Float) = noiseDb < NOISE_LIMIT_DB
fun batteryEnough(percent: Int, charging: Boolean) = charging || percent >= 30

/** Brightness of the middle and of the rest, from the grey values of a picture. Every eighth point is enough. */
fun brightness(y: (Int) -> Int, width: Int, height: Int, rowStride: Int, step: Int = 8): Pair<Float, Float> {
    var inner = 0L; var n = 0; var outer = 0L; var m = 0
    for (row in 0 until height step step) for (col in 0 until width step step) { val v = y(row * rowStride + col); if (col in width / 4 until width * 3 / 4 && row in height / 4 until height * 3 / 4) { inner += v; n++ } else { outer += v; m++ } }
    return (inner.toFloat() / n.coerceAtLeast(1)) to (outer.toFloat() / m.coerceAtLeast(1))
}

// ---------- subtitles ----------
/** Reads an .srt file as it is found in the wild: any line ends, missing numbers, tags inside the text. Lines that are no subtitle are skipped. */
fun readSrt(text: String): List<Said> {
    val time = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})"""); val all = ArrayList<Said>(); val lines = text.removePrefix("\uFEFF").lines(); var i = 0
    fun ms(g: List<String>) = g[0].toLong() * 3_600_000 + g[1].toLong() * 60_000 + g[2].toLong() * 1_000 + g[3].padEnd(3, '0').toLong()
    while (i < lines.size) {
        val m = time.find(lines[i++]) ?: continue; val g = m.groupValues.drop(1); val words = ArrayList<String>()
        while (i < lines.size && lines[i].isNotBlank()) { if (time.containsMatchIn(lines[i])) break; words += lines[i++].replace(Regex("""<[^>]*>|\{\\[^}]*\}"""), "").trim() }
        // Without an empty line between two subtitles the number of the next one would stand at the end of this one.
        if (i < lines.size && time.containsMatchIn(lines[i]) && words.lastOrNull()?.toIntOrNull() != null) words.removeAt(words.lastIndex)
        val t = words.filter { it.isNotEmpty() }.joinToString("\n"); if (t.isNotEmpty()) all += Said(ms(g.take(4)), ms(g.drop(4)), t)
    }
    return all.sortedBy { it.start }
}

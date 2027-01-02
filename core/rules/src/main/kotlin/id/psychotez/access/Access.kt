package id.psychotez.access

/**
 * How the app shows itself to this person.
 * @property easyReading another font, wider letters and lines
 * @property black pure black behind everything in the dark theme, where the pixels of an AMOLED screen are off
 * @property calm no movement except the one that shows the task. Null: as the phone is set
 * @property focus hides the streak, tips and badges during a session. Null: only in Simulation
 * @property leftHanded side keys and handles change sides
 * @property moreTime how much more time a run with a clock gets at first. It can be changed on the first page of each run
 */
data class Access(
    val easyReading: Boolean = false, val black: Boolean = true, val calm: Boolean? = null, val focus: Boolean? = null, val leftHanded: Boolean = false, val moreTime: Double = 1.0,
    val vibration: Boolean = true, val tones: Boolean = true,
) {
    companion object { val TIMES = listOf(1.0, 1.25, 1.5, 2.0) }
}

package id.psychotez.pack

/** Packs that fill a timed part of the day's plan: a sprint, a mini-mock or a lab. */
object BlockPicks {
    const val SPRINT = "sprint"; const val MOCK = "mini-mock"; const val LAB = "lab"
    private val LABS = setOf("spa-vz2", "spa-cubes", "spa-mix", "reason-mix", "code-read", "triage-10", "aon-grid", "aon-motion", "shl-int-num", "shl-int-ded", "shl-int-ind", "core-12", "tasks-9", "etray")

    /** Tests of the same length come as close as possible to [seconds]. Those that were done longest ago, or never, come first. */
    fun of(ref: String, packs: List<Pack>, seconds: Int, last: Map<String, Long>): List<Pack> {
        fun length(p: Pack) = p.totalSeconds ?: p.sizes.firstOrNull()?.seconds
        val fitting = packs.filter { p ->
            val s = length(p); val inTime = s != null && s in (seconds * 0.4).toInt()..(seconds * 1.35).toInt()
            when (ref) {
                // The drills have a place of their own in the plan.
                SPRINT -> inTime && p.group in setOf(PackGroup.SHORT, PackGroup.COMPANY, PackGroup.GAMES) && !p.id.startsWith("drill-")
                MOCK -> inTime && p.group in setOf(PackGroup.COMPANY, PackGroup.OWN, PackGroup.WORK)
                else -> p.id in LABS && (s == null || s <= seconds * 1.6)
            }
        }
        return fitting.sortedWith(compareBy({ last[it.id] ?: 0L }, { kotlin.math.abs((length(it) ?: seconds) - seconds) }, { it.id }))
    }
}

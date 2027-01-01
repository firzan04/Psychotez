package id.psychotez.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Every number of the practice engine, as it is stored in `engine_params`. The values stand in `engine/params-1.json`
 * and nowhere in the code. A new set of values gets a new [version], and the state is worked out again from the answers.
 */
@Serializable
data class EngineParams(
    val version: Int, val irt: Irt, val diff: Diff, val answers: Answers, val rating: Rating, val check: Check, val bkt: Bkt, val speed: Speed, val domains: Domains,
    val fsrs: FsrsWeights, val review: Review, val tiers: List<TierPlan>, val plan: Plan, val day: Day, val streak: StreakRules, val credit: Credit, val pos: Position, val mon: Monitor,
) {
    @Serializable data class Irt(val D: Double, val a0: Double)
    /** @property bank the id of a bank, or a beginning followed by a star. [skill] null means every skill of it */
    @Serializable data class Ladder(val bank: String, val skill: String? = null, val b: List<Double>, val bySteps: Boolean = false)
    @Serializable data class Flat(val bank: String, val skills: List<String> = emptyList(), val b: Double, val noCheck: Boolean = false)
    @Serializable data class Diff(val ladders: List<Ladder>, val flat: List<Flat>, val other: Double, val varItem: Double, val varItemUnknown: Double, val varBank: Double, val varSkill: Double, val suspectP: Double, val suspectTime: Double)
    @Serializable data class Answers(val rapidShare: Double, val rapidFloorMs: Long, val maxReplacements: Int, val repeatAfterDays: Int)
    @Serializable data class Rating(val startOffset: Double, val startVar: Double, val addedVar: Double, val stepVar: Double, val driftVar: Double, val maxVar: Double)
    @Serializable data class Check(
        val priorMean: Double, val priorVar: Double, val gridFrom: Double, val gridStep: Double, val gridPoints: Int, val stopSe: Double, val min: Int, val max: Int, val lowInfo: Double,
        val topCells: Int, val maxPerGroup: Int, val placement: Int, val everyDays: Int, val domainGapDays: Int, val minPool: Int, val minSkills: Int, val poolPerTemplate: Int, val driftVar: Double,
        val itemTimeout: Double, val awayVoidMs: Long, val resumeMs: Long, val lowEffort: Int, val displayBase: Double, val displayFactor: Double,
    )
    @Serializable data class Bkt(
        val L0: Double, val T: Double, val slip: Double, val guessFloor: Double, val low: Double, val high: Double, val mastery: Double, val gate: Double, val minEvidence: Int, val minDays: Int,
        val thinTemplates: Int, val thinMin: Int, val lapse: Double, val bandBelow: Double, val bandAbove: Double, val target: Double, val targetFrom: Double, val targetTo: Double,
        val learnRight: Int, val learnOf: Int, val slow: Double, val perTemplate: Int,
    )
    @Serializable data class Speed(val weight: Double, val clamp: Double, val minCount: Int, val sd: Double, val drillSeconds: Int)
    @Serializable data class Domains(val exact: Map<String, AbilityDomain>, val prefix: Map<String, AbilityDomain>)
    @Serializable data class FsrsWeights(val w: List<Double>, val retention: Double, val maxInterval: Int)
    @Serializable data class Review(val hard: Double, val easy: Double, val repeatGapDays: Int)
    @Serializable data class BlockPlan(val ref: String, val seconds: Int)
    /**
     * @property budget seconds of the whole tier
     * @property finish credit that completes it
     * @property blocks parts that other screens run
     */
    @Serializable data class TierPlan(val tier: Tier, val budget: Int, val finish: Int, val blocks: List<BlockPlan>, val speed: Int, val skills: Int, val openCap: Int, val newPerDay: Int, val targetP: Double)
    @Serializable data class Plan(
        val reviewShare: Double, val reviewFrom: Double, val reviewTo: Double, val stretchShare: Double, val stretchTo: Double, val shareStep: Double,
        val learnP: Double, val reviewP: Double, val stretchP: Double, val costFactor: Double, val costFixed: Int, val exampleCost: Int, val drillCost: Int, val checkCost: Int,
        val learnWeight: Double, val practiseWeight: Double, val maintainWeight: Double, val gapBase: Double, val gapMax: Double, val yesterday: Double,
        val minActive: Int, val runUpDays: Int, val newSkillQuestions: Int, val stretchEvery: Int, val boldTimeout: Double, val finishedPlan: Double, val moreSeconds: Int,
        val suggestDays: Int, val suggestLower: Int, val suggestHigher: Int, val suggestSuccess: Double,
    )
    @Serializable data class Day(val zone: String, val clockBackDays: Int)
    @Serializable data class StreakRules(val freezeMaxHalves: Int, val autoFreeze: Boolean, val restDaysMax: Int)
    @Serializable data class Credit(val questionFactor: Double, val questionSeconds: Int)
    @Serializable data class Position(
        val bars: Map<Bar, Double>, val accuracyWeight: Double, val speedWeight: Double, val speedClamp: Double, val speedCountMax: Int, val shiftVar: Double, val resultSd: Double, val bands: Map<Band, Double>,
        val labelLow: Double, val labelHigh: Double, val maxAgeDays: Int, val minWeight: Double, val resultWindowDays: Int, val gapMargin: Double, val focusLow: Double, val focusHigh: Double, val focusSlope: Double,
        val otherFocus: Double, val shareTolerance: Double,
    )
    @Serializable data class Monitor(val window: Int, val bins: Int, val alarm: Double)

    fun tier(t: Tier) = tiers.first { it.tier == t }
    fun domainOf(skill: String): AbilityDomain? = domains.exact[skill] ?: domains.prefix.entries.find { skill.startsWith(it.key) }?.value

    fun write(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun read(text: String): EngineParams = json.decodeFromString(serializer(), text)
        /** The values that come with this version of the app. */
        val current: EngineParams by lazy { read(resource("params-1.json")) }
        internal fun resource(name: String) = checkNotNull(EngineParams::class.java.getResourceAsStream("/engine/$name")) { name }.bufferedReader().use { it.readText() }
    }
}

/** What a Check measures. [SPEED] is scored by rate. [TECH] and [ENG] have practice and reviews, but no Check. */
enum class AbilityDomain { IND, SPA, NUM, DED, VER, MEM, SPEED, TECH, ENG; val measured get() = this <= MEM; companion object { val CORE = listOf(IND, SPA, NUM, DED, VER) } }
enum class Bar { CUT, ABOVE, TOP }
/** The five bands of a usual test report. */
enum class Band { FAR_BELOW, BELOW, AVERAGE, ABOVE, FAR_ABOVE }

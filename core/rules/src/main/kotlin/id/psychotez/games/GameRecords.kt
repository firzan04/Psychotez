package id.psychotez.games

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What happened in one game: everything that was shown and everything that the user did. Each number of a result comes
 * from here, so it can be worked out again at any time. Times are milliseconds after something was drawn.
 */
@Serializable
sealed interface GameRecord {
    @Serializable @SerialName("balloons") data class Balloons(val played: List<id.psychotez.games.Balloons.Played>) : GameRecord {
        val coins get() = played.filter { !it.burst }.sumOf { it.pumps }; val bursts get() = played.count { it.burst }
        val perColour get() = id.psychotez.games.Balloons.pumps(played); val afterBurst get() = id.psychotez.games.Balloons.afterBurst(played)
    }
    @Serializable @SerialName("sharing") data class Sharing(val sent: Int, val back: Int) : GameRecord
    /** @property moved coins given to the other side, or taken from it when below 0 */
    @Serializable data class FairRound(val mine: Int, val theirs: Int, val moved: Int, val fair: Int)
    @Serializable @SerialName("fairness") data class Fairness(val rounds: List<FairRound>) : GameRecord
    /** @property taps after GO. Below 0 is too early, and above [stopMs] too late */
    @Serializable data class TapRound(val stopMs: Long, val taps: List<Long>) { val good get() = taps.count { it in 0..stopMs }; val early get() = taps.count { it < 0 }; val late get() = taps.count { it > stopMs }; val perSecond get() = good * 1000.0 / stopMs }
    @Serializable @SerialName("keypress") data class Keypress(val rounds: List<TapRound>) : GameRecord { val perSecond get() = rounds.map { it.perSecond }.averageOrNull(); val early get() = rounds.sumOf { it.early }; val late get() = rounds.sumOf { it.late } }
    @Serializable data class DigitRow(val shown: List<Int>, val typed: List<Int>) { val right get() = shown == typed }
    @Serializable @SerialName("digits") data class Digits(val rows: List<DigitRow>) : GameRecord { val longest get() = rows.filter { it.right }.maxOfOrNull { it.shown.size } ?: 0 }
    @Serializable data class EffortRound(val offer: Effort.Offer, val hard: Boolean, val done: Boolean, val paid: Int)
    @Serializable @SerialName("effort") data class EffortGame(val rounds: List<EffortRound>) : GameRecord { val coins get() = rounds.sumOf { it.paid }; val hardShare get() = Effort.hardShare(rounds.map { it.offer }, rounds.map { it.hard }) }
    /** @property ms null when nothing was tapped */
    @Serializable data class StopRound(val sign: StopSigns.Sign, val ms: Long?)
    @Serializable @SerialName("stop") data class Stop(val rounds: List<StopRound>) : GameRecord {
        val wrongTaps get() = rounds.count { !it.sign.go && it.ms != null }; val waits get() = rounds.count { !it.sign.go }; val missed get() = rounds.count { it.sign.go && it.ms == null }; val ms get() = rounds.filter { it.sign.go }.mapNotNull { it.ms }.averageOrNull()
    }
    /** @property draws the deck itself, not the place where it lay */
    @Serializable @SerialName("cards") data class Cards(val draws: List<Int>, val coins: Int) : GameRecord { val byQuarter get() = Decks.byQuarter(draws, draws.size.coerceAtLeast(1)) }
    @Serializable data class ArrowRound(val trial: Arrows.Trial, val saidLeft: Boolean?, val ms: Long) { val right get() = saidLeft == trial.answerLeft }
    @Serializable @SerialName("arrows") data class ArrowGame(val rounds: List<ArrowRound>) : GameRecord {
        private fun ms(changed: Boolean) = rounds.filter { it.trial.changed == changed && it.right }.map { it.ms }.averageOrNull()
        val right get() = rounds.count { it.right }; val msSame get() = ms(false); val msChanged get() = ms(true)
        fun wrong(changed: Boolean) = rounds.count { it.trial.changed == changed && !it.right }; fun all(changed: Boolean) = rounds.count { it.trial.changed == changed }
    }
    @Serializable @SerialName("lengths") data class LengthGame(val richLong: Boolean, val trials: List<Lengths.Trial>, val saidLong: List<Boolean>) : GameRecord { val right get() = trials.zip(saidLong).count { it.first.long == it.second }; val coins get() = trials.zip(saidLong).count { it.first.long == it.second && it.first.pays }; val lean get() = Lengths.lean(richLong, trials, saidLong) }
    /** @property firstMs thinking before the first move */
    @Serializable data class TowerRound(val best: Int, val moves: Int, val solved: Boolean, val firstMs: Long)
    @Serializable @SerialName("towers") data class TowerGame(val rounds: List<TowerRound>) : GameRecord { val solved get() = rounds.count { it.solved }; val shortest get() = rounds.count { it.solved && it.moves == it.best }; val moves get() = rounds.filter { it.solved }.sumOf { it.moves }; val best get() = rounds.filter { it.solved }.sumOf { it.best } }
    @Serializable data class FaceRound(val face: Faces.Face, val said: Feeling, val ms: Long)
    @Serializable @SerialName("faces") data class FaceGame(val rounds: List<FaceRound>) : GameRecord { fun same(story: Boolean) = rounds.count { it.face.story == story && it.said == it.face.feeling }; fun all(story: Boolean) = rounds.count { it.face.story == story } }
    @Serializable @SerialName("predict") data class PredictGame(val days: List<Predict.Day>, val saidSun: List<Boolean>) : GameRecord { fun right(half: Int): Int = days.indices.count { it * 2 / days.size == half && days[it].sun == saidSun[it] }; val half get() = days.size / 2 }
    /** @property side null when the time ran out */
    @Serializable data class TicketRound(val ticket: Tickets.Ticket, val side: Int?, val ms: Long) { val right get() = side == ticket.side }
    @Serializable @SerialName("tickets") data class TicketGame(val rounds: List<TicketRound>) : GameRecord {
        val right get() = rounds.count { it.right }
        /** Tickets until the new rule was followed again, on average over all changes. */
        val untilFound get() = rounds.indices.filter { rounds[it].ticket.changed }.map { from -> var n = 0; while (from + n < rounds.size && !rounds[from + n].right) n++; n }.averageOrNull()
    }
    @Serializable @SerialName("energy") data class EnergyGame(val means: List<Int>, val picks: List<Int>, val gains: List<Int>) : GameRecord {
        val total get() = gains.sum(); val best get() = means.indexOf(means.max())
        /** Share of the best generator in each third of the game. */
        val bestShare get() = picks.withIndex().groupBy { it.index * 3 / picks.size }.toSortedMap().values.map { t -> t.count { it.value == best }.toDouble() / t.size }
        /** Rounds until every generator had been tried. Null when one never was. */
        val allTried get() = means.indices.map { g -> picks.indexOf(g) }.let { at -> if (at.any { it < 0 }) null else at.max() + 1 }
    }
    @Serializable data class DialRound(val turn: Dial.Turn, val at: Double) { val off get() = Dial.off(turn, at); val hit get() = Dial.hit(turn, at) }
    @Serializable @SerialName("dial") data class DialGame(val rounds: List<DialRound>) : GameRecord { val hits get() = rounds.count { it.hit }; /** Milliseconds. Above 0 is late. */ val offMs get() = rounds.map { it.off * 1000 / it.turn.speed }.averageOrNull() }
}

/** One answer of a game that measures time. @property ms 0 when nothing was tapped, which can be right */
data class Reaction(val ms: Long, val right: Boolean)
/** The rounds of a game in which each answer has a time, or nothing. A tap on a stop sign is a wrong one. */
val GameRecord.reactions: List<Reaction> get() = when (this) {
    is GameRecord.Stop -> rounds.map { Reaction(it.ms ?: 0, it.sign.go == (it.ms != null)) }
    is GameRecord.ArrowGame -> rounds.map { Reaction(it.ms, it.right) }
    is GameRecord.TicketGame -> rounds.map { Reaction(it.ms, it.right) }
    else -> emptyList()
}

/** The one number of a game that can grow with practice. Null where nothing is better or worse. @property share it is a share of 1, otherwise a count */
data class Measure(val value: Double, val share: Boolean)
val GameRecord.measure: Measure? get() {
    fun share(right: Int, all: Int) = if (all == 0) null else Measure(right.toDouble() / all, true)
    return when (this) {
        is GameRecord.Digits -> Measure(longest.toDouble(), false)
        is GameRecord.Stop -> share(rounds.count { it.sign.go == (it.ms != null) }, rounds.size); is GameRecord.ArrowGame -> share(right, rounds.size)
        is GameRecord.LengthGame -> share(right, trials.size); is GameRecord.TowerGame -> share(shortest, rounds.size); is GameRecord.TicketGame -> share(right, rounds.size); is GameRecord.DialGame -> share(hits, rounds.size)
        else -> null
    }
}

/** What one game shows to work on. */
enum class GameTip { HOLD_BACK, LOOK_FIRST, NEW_RULE, WATCH_RULE, PLAN, GROUP_DIGITS, PRESS_SOONER, PRESS_LATER, COMPARE, STEADY }
fun gameTip(r: GameRecord): GameTip? = when (r) {
    is GameRecord.Stop -> if (r.waits > 0 && r.wrongTaps * 5 > r.waits) GameTip.HOLD_BACK else if (r.missed * 10 > r.rounds.size) GameTip.LOOK_FIRST else GameTip.STEADY
    is GameRecord.ArrowGame -> { val same = r.msSame; val new = r.msChanged; if (r.rounds.isEmpty()) null else if (r.right < 0.8 * r.rounds.size) GameTip.LOOK_FIRST else if (same != null && new != null && new - same > 150) GameTip.NEW_RULE else GameTip.STEADY }
    is GameRecord.TicketGame -> if (r.rounds.isEmpty()) null else if ((r.untilFound ?: 0.0) > 2) GameTip.WATCH_RULE else if (r.right < 0.8 * r.rounds.size) GameTip.LOOK_FIRST else GameTip.STEADY
    is GameRecord.TowerGame -> if (r.rounds.isEmpty()) null else if (r.shortest < r.rounds.size) GameTip.PLAN else GameTip.STEADY
    is GameRecord.Digits -> GameTip.GROUP_DIGITS
    is GameRecord.DialGame -> { val off = r.offMs; if (off == null) null else if (r.hits >= 0.8 * r.rounds.size) GameTip.STEADY else if (off > 30) GameTip.PRESS_SOONER else if (off < -30) GameTip.PRESS_LATER else GameTip.STEADY }
    is GameRecord.LengthGame -> if (r.trials.isEmpty()) null else if (r.right < 0.8 * r.trials.size) GameTip.COMPARE else GameTip.STEADY
    else -> null
}

package id.psychotez.etray

import id.psychotez.pack.Both
import kotlinx.serialization.Serializable

/** One email of a working day. [best] and [worst] are letters of [responses]. */
@Serializable
data class Mail(
    val number: Int, val arriveSec: Int, val lane: Lane, val best: String, val worst: String,
    val sender: Both, val subject: Both, val body: Both, val responses: Map<String, Both>, val reason: Both,
)
@Serializable data class DiaryLine(val start: String, val end: String, val id: String, val en: String)
@Serializable data class Scenario(val id: String, val title: Both, val startsAt: String, val briefing: List<Both>, val diary: List<DiaryLine>, val mails: List<Mail>)

/**
 * What the user has done with the emails. All times are milliseconds of the exercise clock.
 * A sent email is closed: nothing below changes it any more.
 */
@Serializable
data class Inbox(
    val arrived: Map<Int, Long> = emptyMap(), val opened: Set<Int> = emptySet(), val lanes: Map<Int, Lane> = emptyMap(),
    val most: Map<Int, String> = emptyMap(), val least: Map<Int, String> = emptyMap(), val sent: Map<Int, Long> = emptyMap(),
) {
    /**
     * Brings in every email whose time has come. When the inbox is empty the next one comes at once, so that nobody waits.
     * @param factor how much longer than planned everything takes. Null for no time limit: then one email follows each sent one
     */
    fun arrivals(all: List<Mail>, now: Long, factor: Double?): Inbox {
        val waiting = all.filter { it.number !in arrived }.sortedBy { it.arriveSec }; val first = all.count { it.arriveSec == 0 }
        val due = if (factor == null) waiting.take((first + sent.size - arrived.size).coerceAtLeast(0)) else waiting.filter { it.arriveSec * 1000 * factor <= now }
        val new = due.associate { it.number to (if (factor == null || it.arriveSec == 0) (if (arrived.isEmpty()) 0L else now) else (it.arriveSec * 1000 * factor).toLong()) }
        val next = copy(arrived = arrived + new)
        if (next.arrived.keys.any { it !in next.sent }) return next
        val one = all.filter { it.number !in next.arrived }.minByOrNull { it.arriveSec } ?: return next
        // After the last send and not with it, because the order of work is judged by what was there.
        return next.copy(arrived = next.arrived + (one.number to maxOf(now, (sent.values.maxOrNull() ?: 0) + 1)))
    }
    private fun open(mail: Int) = mail in arrived && mail !in sent
    fun opened(mail: Int) = if (mail in arrived) copy(opened = opened + mail) else this
    fun lane(mail: Int, lane: Lane?) = if (!open(mail)) this else copy(lanes = if (lane == null) lanes - mail else lanes + (mail to lane))
    /** The same response cannot be both. A second tap takes the mark away. */
    fun most(mail: Int, letter: String) = if (!open(mail)) this else if (most[mail] == letter) copy(most = most - mail) else copy(most = most + (mail to letter), least = if (least[mail] == letter) least - mail else least)
    fun least(mail: Int, letter: String) = if (!open(mail)) this else if (least[mail] == letter) copy(least = least - mail) else copy(least = least + (mail to letter), most = if (most[mail] == letter) most - mail else most)
    fun ready(mail: Int) = open(mail) && mail in lanes && mail in most && mail in least
    fun send(mail: Int, now: Long) = if (ready(mail)) copy(sent = sent + (mail to now)) else this
    val unsent get() = arrived.keys.count { it !in sent }

    fun answer(mail: Int) = MailAnswer(lanes[mail], most[mail]?.first(), least[mail]?.first(), sent[mail]?.toInt())
}

/** @property order null when no two emails could have been sent in the wrong order */
data class InboxScore(val lane: Int, val responses: Int, val order: Double?, val sent: Int, val of: Int) { val points get() = lane + responses; val max get() = of * 6 }

fun Mail.key(arrivedMs: Long) = MailKey("$number", arrivedMs.toInt(), lane, best.first(), worst.first())
/** An email that was never sent counts zero, whatever was marked on it. */
fun Mail.score(inbox: Inbox): MailScore = if (number in inbox.sent) scoreMail(key(0), inbox.answer(number)) else MailScore(0, 0, 0)
fun score(mails: List<Mail>, inbox: Inbox): InboxScore {
    val each = mails.map { it.score(inbox) }; val there = mails.filter { it.number in inbox.arrived }
    return InboxScore(each.sumOf { it.lanePoints }, each.sumOf { it.mostPoints + it.leastPoints }, orderQuality(there.map { it.key(inbox.arrived.getValue(it.number)) }, there.associate { "${it.number}" to inbox.answer(it.number) }), inbox.sent.size, mails.size)
}

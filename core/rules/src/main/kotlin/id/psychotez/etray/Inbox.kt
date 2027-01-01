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

/** What an inbox shows to work on, the most useful first. */
enum class MailTip { UNSENT, TOO_LATE, TOO_EARLY, ORDER, BEST, WORST }
/** Among the emails that were sent. @property later judged less urgent than they are. @property sooner judged more urgent than they are */
data class MailCounts(val sent: Int, val later: Int, val sooner: Int, val best: Int, val worst: Int)
fun counts(mails: List<Mail>, inbox: Inbox): MailCounts {
    val sent = mails.filter { it.number in inbox.sent }; fun off(m: Mail) = (inbox.lanes[m.number] ?: m.lane).ordinal - m.lane.ordinal
    return MailCounts(sent.size, sent.count { off(it) > 0 }, sent.count { off(it) < 0 }, sent.count { inbox.most[it.number] == it.best }, sent.count { inbox.least[it.number] == it.worst })
}
fun mailTips(mails: List<Mail>, inbox: Inbox): List<MailTip> = buildList {
    val c = counts(mails, inbox); val s = score(mails, inbox)
    if (s.sent < s.of) add(MailTip.UNSENT)
    if (c.later >= 2 && c.later >= c.sooner) add(MailTip.TOO_LATE) else if (c.sooner >= 2) add(MailTip.TOO_EARLY)
    if ((s.order ?: 1.0) < 0.75) add(MailTip.ORDER)
    if (c.sent >= 3 && c.best < 0.7 * c.sent) add(MailTip.BEST)
    if (c.sent >= 3 && c.worst < 0.7 * c.sent) add(MailTip.WORST)
}.take(3)

/** Something that happened in the exercise. [mail] is the number of an email, and it only counts where the name speaks of one. */
data class MailEvent(val at: Long, val name: String, val mail: Int)
/** How long each email stood open before it was sent, without pauses. An email that was sent can stay open to show what was best, and that time is not counted. */
fun openTimes(events: List<MailEvent>): Map<Int, Long> {
    val all = HashMap<Int, Long>(); var open: Int? = null; var since = 0L; val sent = HashSet<Int>()
    fun stop(at: Long) { open?.let { if (it !in sent) all[it] = (all[it] ?: 0) + at - since }; since = at }
    for (e in events) when (e.name) {
        "mail_opened" -> { stop(e.at); open = e.mail }
        "mail_sent" -> { stop(e.at); sent += e.mail }
        "mail_closed" -> { stop(e.at); open = null }
        "session_paused", "time_up" -> stop(e.at)
        "session_resumed" -> since = e.at
    }
    return all
}

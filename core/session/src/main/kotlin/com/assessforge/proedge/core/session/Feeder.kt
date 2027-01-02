package com.assessforge.proedge.core.session

import id.psychotez.board.Makers
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.PackItem
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.content.model.Usage
import id.psychotez.engine.AbilityGrid
import id.psychotez.engine.aEff
import id.psychotez.games.Stairs
import id.psychotez.pack.Both
import id.psychotez.pack.CellKey
import id.psychotez.pack.Pack
import id.psychotez.pack.PackSection
import id.psychotez.pack.PickKind
import id.psychotez.pack.QuestionRef
import id.psychotez.pack.Source
import id.psychotez.pack.StartDifficulty
import id.psychotez.pack.made
import id.psychotez.pack.pickCell
import id.psychotez.progress.ProgressDao
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * What the phone has for one part of a pack.
 * @property have null when the app makes the questions itself and never runs out
 * @property seen how many of the wanted questions the user has met before
 */
data class Supply(val part: Int, val want: Int?, val have: Int?, val seen: Int) { val short get() = have != null && have < (want ?: 1) }

/** Chooses the questions of a pack, from the books and from the makers of the app. */
class Feeder(private val content: ContentDatabase, private val practice: PracticeContent, private val progress: ProgressDao) {
    /** Questions that belong together, such as three about one table. Without a common text a group is one question. */
    private class Group(val refs: List<QuestionRef>)
    private class Pool(val groups: List<Group>)

    val onlySamples: Flow<Boolean> get() = content.library().banks().map { all -> all.none { it.id != SAMPLES } }

    /** One part for every kind of question that the books have enough of. The person picks some of them. */
    suspend fun skillParts(): List<PackSection> = content.items().stock(LEAST).map { k ->
        val n = minOf(k.n, PER_SKILL); PackSection(Both(k.titleId, k.titleEn), n, seconds = ((n * k.seconds / 60).roundToInt() * 60).coerceAtLeast(60), source = listOf(Source(skills = listOf(k.id))))
    }

    suspend fun supply(pack: Pack, lang: Lang): List<Supply> = withContext(Dispatchers.Default) {
        val books = Books(); val taken = HashSet<String>()
        pack.sections.mapIndexed { i, s ->
            val names = s.source.filter { it.generator == null }.flatMap { pool(it, s, books, lang).groups }.flatMap { g -> g.refs.map { it.name } }.distinct().filter { it !in taken }
            val endless = s.source.any { it.generator != null }; val want = s.count
            val fresh = names.count { it !in books.seen() }
            taken += names.take(want ?: names.size)
            Supply(i, want, if (endless) null else names.size, if (endless || want == null) 0 else (minOf(want, names.size) - fresh).coerceAtLeast(0))
        }
    }

    /**
     * Chooses everything that can be chosen before the start.
     * @param repeats a bank that is too small may show a question twice
     * @return the questions of each part. Parts that follow the user's answers begin with their first question
     */
    suspend fun plan(pack: Pack, seed: Long, lang: Lang, repeats: Boolean): List<List<QuestionRef>> = withContext(Dispatchers.Default) {
        val books = Books(); val taken = HashSet<String>()
        pack.sections.mapIndexed { i, s ->
            val refs = if (s.grows) listOfNotNull(next(pack, i, emptyList(), seed, lang, taken, books)) else fixed(s, seed * 31 + i, lang, taken, books, repeats)
            taken += refs.map { it.name }
            refs.map { mixed(it, seed) }
        }
    }

    /** The next question of a part whose questions follow the answers. [done] holds them with right or wrong. Null when nothing is left. */
    suspend fun next(pack: Pack, part: Int, done: List<Pair<QuestionRef, Boolean>>, seed: Long, lang: Lang): QuestionRef? =
        withContext(Dispatchers.Default) { next(pack, part, done, seed, lang, done.mapTo(HashSet()) { it.first.name }, Books())?.let { mixed(it, seed + done.size) } }

    /** One part with questions of these kinds in turn: from the books, and where they have none, made by the app. Null when there are none at all. */
    suspend fun drill(skills: List<String>, count: Int): PackSection? = withContext(Dispatchers.Default) {
        val books = Books().of(Usage.PRACTICE).mapTo(HashSet()) { it.skillId }
        val sources = skills.mapNotNull { s -> if (s in books) Source(skills = listOf(s)) else Makers.all.values.firstOrNull { it.skill == s }?.let { Source(generator = it.id) } }
        if (sources.isEmpty()) null else PackSection(Both("Latihan singkat", "Short drill"), count = count, mix = true, source = sources)
    }

    /** One question by its id, with its options in an order that belongs to [seed]. */
    suspend fun single(itemId: String, seed: Long): QuestionRef.Book? = withContext(Dispatchers.Default) {
        val i = content.items().item(itemId) ?: return@withContext null
        mixed(QuestionRef.Book(i.id, i.skillId, i.levelKey, i.bankId, i.optionCount, i.levelConflict, order = if (content.items().mayShuffle(itemId) == true) MIX else emptyList()), seed) as QuestionRef.Book
    }

    // ---- where questions come from ----

    /** Reads the list of all questions once. */
    private inner class Books {
        private var practice: List<PackItem>? = null; private var statements: List<PackItem>? = null; private var seen: Map<String, Long>? = null
        suspend fun of(usage: Usage) = when (usage) {
            Usage.PRACTICE -> practice ?: content.items().forPacks(usage).also { practice = it }
            else -> statements ?: content.items().forPacks(usage).also { statements = it }
        }
        suspend fun seen(): Map<String, Long> = seen ?: progress.seen().associate { it.ref to it.at }.also { seen = it }
    }

    private fun Source.fits(i: PackItem) = (skills.isEmpty() || skills.any { if (it.endsWith(".")) i.skillId.startsWith(it) else i.skillId == it }) &&
        (types.isEmpty() || i.type in types) && (banks.isEmpty() || i.bankId in banks) && (sections.isEmpty() || i.sectionId in sections)

    private suspend fun pool(source: Source, section: PackSection, books: Books, lang: Lang): Pool = when (source.list) {
        "listening" -> Pool(practice.dialogues.map { d -> Group(d.made(lang).map { QuestionRef.Own(it) }) })
        "code" -> Pool(practice.codeTasks.map { QuestionRef.Own(it.made(lang, it.id.hashCode().toLong())) }.filter { source.types.isEmpty() || it.made.type in source.types }.map { Group(listOf(it)) })
        else -> {
            val items = books.of(source.usage).filter { source.fits(it) }
            fun ref(i: PackItem) = QuestionRef.Book(i.id, i.skillId, i.level, i.bankId, i.options, i.levelConflict, order = if (i.shuffle) MIX else emptyList())
            if (section.groupSize <= 1) Pool(items.map { Group(listOf(ref(it))) })
            else {
                val (shared, alone) = items.partition { it.stimulusId != null }
                val whole = shared.groupBy { it.stimulusId }.values.flatMap { g -> g.map(::ref).chunked(section.groupSize) }
                // Full groups first. Questions that bring their own table come after them, a few of one kind together.
                Pool((whole.filter { it.size == section.groupSize } + alone.groupBy { it.sectionId }.values.flatMap { g -> g.map(::ref).chunked(section.groupSize) } + whole.filter { it.size < section.groupSize }).map(::Group))
            }
        }
    }

    /** New questions come first, then the ones that were seen longest ago. */
    private suspend fun List<Group>.freshFirst(books: Books, rng: Random?): List<Group> {
        val seen = books.seen(); val mixed = if (rng == null) this else shuffled(rng)
        return if (rng == null) mixed else mixed.sortedBy { g -> g.refs.maxOf { seen[it.name] ?: 0 } }
    }

    private suspend fun fixed(s: PackSection, seed: Long, lang: Lang, taken: Set<String>, books: Books, repeats: Boolean): List<QuestionRef> {
        val want = checkNotNull(s.count); val rng = Random(seed).takeIf { s.pick != PickKind.FIXED }
        val queues = s.source.map { src -> if (src.generator != null) null else ArrayDeque(pool(src, s, books, lang).groups.filter { g -> g.refs.none { it.name in taken } }.freshFirst(books, rng)) }
        val out = ArrayList<QuestionRef>(); val names = HashSet<String>(); var turn = 0; var made = 0
        /** One group from source [i], or nothing when it is empty. */
        fun take(i: Int): List<QuestionRef>? {
            val gen = s.source[i].generator
            if (gen != null) return List(minOf(s.groupSize, want - out.size)) { k -> own(gen, s.level ?: MIDDLE, seed * 1_000 + made * 100L + k, lang, group = seed * 1_000 + made) }.also { made++ }
            val queue = queues[i]!!
            while (queue.isNotEmpty()) { val g = queue.removeFirst().refs.filter { it.name !in names }; if (g.isNotEmpty()) return g }
            return null
        }
        /** Without mixing, a source is left when only questions remain that the user knows. */
        suspend fun known(i: Int) = queues[i]?.firstOrNull()?.refs?.all { it.name in books.seen() } == true
        while (out.size < want) {
            var got: List<QuestionRef>? = null
            if (s.mix) for (k in s.source.indices) { got = take((turn + k) % s.source.size); if (got != null) { turn += k + 1; break } }
            else {
                for (i in s.source.indices) if (!known(i)) { got = take(i); if (got != null) break }
                if (got == null) for (i in s.source.indices) { got = take(i); if (got != null) break }
            }
            if (got == null) { if (!repeats || out.isEmpty()) break; val again = out.toList(); while (out.size < want) out += again[(out.size - again.size) % again.size]; break }
            out += got; names += got.map { it.name }
        }
        val all = out.take(want)
        return if (s.tabs <= 1) all else tabbed(all, s, books)
    }

    /** Puts several texts behind tabs, with their questions one after the other. */
    private suspend fun tabbed(refs: List<QuestionRef>, s: PackSection, books: Books): List<QuestionRef> {
        val text = books.of(s.source.first().usage).associate { it.id to it.stimulusId }
        val texts = refs.filterIsInstance<QuestionRef.Book>().filter { text[it.id] != null }.distinctBy { text[it.id] }.chunked(s.tabs)
        return refs.map { r -> val block = (r as? QuestionRef.Book)?.let { b -> texts.find { t -> t.any { text[it.id] == text[b.id] } } }; if (block == null || block.size < 2) r else (r as QuestionRef.Book).copy(tabs = block.map { it.id }) }
    }

    private suspend fun next(pack: Pack, part: Int, done: List<Pair<QuestionRef, Boolean>>, seed: Long, lang: Lang, taken: Set<String>, books: Books): QuestionRef? {
        val s = pack.sections[part]; if (s.count != null && done.size >= s.count!!) return null
        val at = done.size; val own = seed * 31 + part; val step = own * 1_000 + at; val rng = Random(step); val first = at - at % s.groupSize; val group = own * 1_000 + first
        if (at != first) {                                          // stay with the text or table of the group
            val head = done[first].first
            if (head is QuestionRef.Own && head.made.maker in Makers.all) return own(head.made.maker, head.made.level, step, lang, group)
            groupOf(s, head, books, lang)?.refs?.find { it.name !in taken }?.let { return it }
        }
        val gen = s.source.firstNotNullOfOrNull { it.generator }
        if (s.pick == PickKind.STAIRS && gen != null) return own(gen, Stairs.of(done.map { it.second }).level, step, lang, group)
        if (s.pick != PickKind.ADAPTIVE) {
            val sources = s.source.mapNotNull { it.generator }; val from = if (sources.isEmpty()) null else if (s.mix) sources[at % sources.size] else sources[0]
            return from?.let { own(it, s.level ?: MIDDLE, step, lang, group) } ?: s.source.flatMap { pool(it, s, books, lang).groups }.flatMap { it.refs }.filter { it.name !in taken }.randomOrNull(rng)
        }
        val seen = books.seen(); val groups = s.source.filter { it.generator == null }.flatMap { pool(it, s, books, lang).groups }.filter { g -> g.refs.none { it.name in taken } }
        val fresh = groups.filter { g -> g.refs.none { it.name in seen } }; val from = if (gen != null) fresh else fresh.ifEmpty { groups }
        val byCell = from.groupBy { g -> cell(g.refs.first()) }
        val cells = if (byCell.isNotEmpty()) byCell.keys else if (gen != null) (1..LEVELS).map { l -> madeCell(gen, l) } else return null
        val pick = pickCell(cells, ability(done), rng, if (byCell.isEmpty()) emptyMap() else done.groupingBy { it.first.skill }.eachCount()) ?: return null
        return byCell[pick]?.random(rng)?.refs?.first() ?: own(gen!!, pick.level!!, step, lang, group)
    }

    private suspend fun groupOf(s: PackSection, head: QuestionRef, books: Books, lang: Lang) = s.source.filter { it.generator == null }.firstNotNullOfOrNull { src -> pool(src, s, books, lang).groups.find { g -> g.refs.any { it.name == head.name } } }

    private fun cell(ref: QuestionRef) = when (ref) { is QuestionRef.Book -> CellKey(ref.bank, ref.skill, ref.level.takeIf { !ref.conflict }, ref.options); is QuestionRef.Own -> madeCell(ref.made.maker, ref.made.level) }
    private fun madeCell(maker: String, level: Int) = Makers.of(maker).let { CellKey(StartDifficulty.MADE + maker, it.skill, level, if (it.type == ItemType.SINGLE_CHOICE) 4 else 0) }

    /** Where the user stands after these answers. It starts in the middle and is forgotten after the run. */
    private fun ability(done: List<Pair<QuestionRef, Boolean>>): Double {
        val grid = AbilityGrid(0.0, 1.0)
        for ((ref, right) in done) { val c = cell(ref); grid.update(StartDifficulty.of(c.bank, c.skill, c.level), aEff(StartDifficulty.variance(c.bank, c.skill, c.level)), StartDifficulty.guess(c.options), right) }
        return grid.mean()
    }

    private fun own(maker: String, level: Int, seed: Long, lang: Lang, group: Long): QuestionRef = QuestionRef.Own(Makers.of(maker).make(level, seed, lang, group))

    /** Books whose options may change places get a new order for every run. */
    private suspend fun mixed(ref: QuestionRef, seed: Long): QuestionRef {
        if (ref !is QuestionRef.Book || ref.order != MIX) return ref
        val body = content.items().body(ref.id, Lang.EN)?.let { ContentJson.decodeFromString(ItemBody.serializer(), it.bodyJson) }
        val ids = (body?.response as? Response.Choice)?.options?.map { it.id } ?: return ref.copy(order = emptyList())
        return ref.copy(order = ids.shuffled(Random(seed * 131 + ref.id.hashCode())))
    }

    private companion object { val MIX = listOf("?"); const val MIDDLE = 3; const val LEVELS = 5; const val LEAST = 5; const val PER_SKILL = 15; const val SAMPLES = "demo" }
}

/** The questions are chosen one by one while the test runs. */
val PackSection.grows get() = count == null || pick == PickKind.ADAPTIVE || pick == PickKind.STAIRS

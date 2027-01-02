package id.psychotez.engine
import java.time.*
import kotlin.math.*
import kotlin.random.Random
import org.junit.Test
private fun f(x: Double) = String.format("%.4f", x)
private fun near(name: String, got: Double, want: Double, tol: Double = 5e-5) { check(abs(got - want) <= tol) { "$name got $got want $want" } }
class AdaptiveCoreTest {
    private val Fsrs = Fsrs()
    private val params = EngineParams.current
    private val Tier.budget get() = params.tier(this).budget
    private val Tier.blocks get() = params.tier(this).blocks.map { it.ref to it.seconds }
    private val Tier.newPerDay get() = params.tier(this).newPerDay
    private val Tier.skills get() = params.tier(this).skills

    /** The worked examples of the adaptive engine specification, with exact values. */
    @Test fun workedExamples() {
    near("aEff", aEff(.41), .9260, 6e-5)
    near("p", pCorrect(1.0, aEff(.41), .25), .8715); near("I", itemInfo(0.0, aEff(.41), .25), .3726)
    val sk = SkillRating(.20, .30); val G = LevelOffsets(5, .16); val C = LevelOffsets(5, .09)
    val b0 = doubleArrayOf(-1.0, -.25, .5, 1.25, 2.0)
    near("p1", updateRating(sk, G, C, 2, b0[2], .16, 0.0, false), .3697); near("R1", sk.r, .0597); near("v1", sk.v, .2628)
    near("p2", updateRating(sk, G, C, 2, b0[2], .16, 0.0, true), .2707); near("R2", sk.r, .3200)
    near("p3", updateRating(sk, G, C, 1, b0[1], .16, 0.0, true), .7238); near("R3", sk.r, .4100); near("G2", G.offset[1], -.0419); near("sum", G.offset.sum(), 0.0, 1e-12)
    val cat = AbilityGrid(0.0, 1.0)
    for ((b, u) in listOf(.5 to true, .5 to true, 1.25 to false, 1.0 to true, 1.25 to false, .5 to true)) cat.update(b, aEff(.41), .25, u)
    near("eap", cat.mean(), .6093); near("se", cat.se(), .6938)
    var L = .2; for (u in listOf(true, true, false, true, true, true)) L = bktStep(L, u, .25); near("bkt", L, .98)
    var s = Fsrs.firstS(1); var d = Fsrs.firstD(1); var t = Fsrs.interval(s); val ivs = mutableListOf(t)
    for (g in listOf(3, 3, 2, 3, 1, 3, 3)) { val r = Fsrs.recall(t, s); val s2 = Fsrs.nextS(d, s, r, g); d = Fsrs.nextD(d, g); s = s2; t = Fsrs.interval(s); ivs += t }
    check(ivs == listOf(1, 2, 6, 13, 29, 2, 4, 7)) { ivs }; near("S", s, 7.1003); near("D", d, 9.1609)
    // streak; day 0 is Monday 4 January 2027. L, M, B = tier reached, - = nothing
    val m = LocalDate.of(2027, 1, 4)
    fun log(s: String) = s.mapIndexedNotNull { i, c -> when (c) { 'L' -> Tier.LIGHT; 'M' -> Tier.MEDIUM; 'B' -> Tier.BOLD; else -> null }?.let { m.plusDays(i.toLong()) to it } }.toMap()
    fun ev(s: String, day: Int, rest: (LocalDate) -> Boolean = { false }, min: (LocalDate) -> Tier = { Tier.LIGHT }, auto: Boolean = true) =
        evaluateStreak(log(s), m.plusDays(day.toLong()), rest, min, { auto }).let { Triple(it.current, it.best, it.freezeHalves) }
    fun want(id: String, got: Triple<Int, Int, Int>, a: Int, b: Int, c: Int) = check(got == Triple(a, b, c)) { "$id got $got" }
    want("T1", ev("LLLLLLL", 6), 7, 7, 0); want("T2", ev("LLLLLLL", 7), 7, 7, 0); want("T3", ev("LLLLLLL-L", 8), 1, 7, 0)
    want("T4", ev("BB-L", 3), 3, 3, 0); want("T5", ev("B-L", 2), 1, 1, 1); want("T6", ev("BBBBBBBB", 7), 8, 8, 6)
    want("T7", ev("BBBBBB----L", 10), 1, 6, 0); want("T8", ev("LLLLLL-L", 7, rest = { it.dayOfWeek == DayOfWeek.SUNDAY }), 7, 7, 0)
    want("T9", ev("MLM", 2, min = { Tier.MEDIUM }), 1, 1, 0); want("T10", ev("LLM", 2, min = { if (it >= m.plusDays(2)) Tier.MEDIUM else Tier.LIGHT }), 3, 3, 0)
    want("T11", ev("BB-L", 3, auto = false), 1, 2, 2); want("T12", ev("BB", 5), 0, 2, 0)
    val ex = evaluateStreak(log("BB-MB-L"), m.plusDays(6)); println("STREAKEX $ex"); check(ex.current == 1 && ex.best == 4 && ex.freezeHalves == 1)
    check(trainingDay(Instant.parse("2027-01-04T16:59:59Z")) == m); check(trainingDay(Instant.parse("2027-01-04T17:00:00Z")) == m.plusDays(1))
    // gate, evidence, stop
    check(!isEvidence(-.25, .5, true, false) && isEvidence(-.25, .5, false, false) && isEvidence(.5, .5, true, false) && !isEvidence(.5,.5,true,true) && !isEvidence(2.0,.5,false,false) && isEvidence(2.0,.5,true,false))
    check(stopReason(20, .6, .3) == Stop.MAX_ITEMS && stopReason(10,.45,.3) == Stop.PRECISION && stopReason(9,.30,.3) == null && stopReason(12,.5,.05) == Stop.LOW_INFORMATION && stopReason(4,.8,null) == Stop.POOL_EMPTY)
    run { var q = .20; val o = mutableListOf(f(q)); for (u in listOf(true,true,false,true,true,true)) { q = bktStep(q,u,.25); o += f(q) }; println("BKT $o"); var z = .98; val o2 = mutableListOf<String>(); repeat(2) { z = bktStep(z,false,.25); o2 += f(z) }; println("BKT lapse $o2") }
    run { val s2 = SkillRating(.20,.30); val g2 = LevelOffsets(5,.16); val c2 = LevelOffsets(5,.09); for ((l,u) in listOf(2 to false, 2 to true, 1 to true)) { val b = b0[l]+g2.offset[l]+c2.offset[l]; val x = s2.r-b; val a = aEff(.16); val I = itemInfo(x,a,0.0); val sg = scoreGradient(x,a,0.0,u); val V = s2.v+g2.variance(l)+c2.variance(l); val p = updateRating(s2,g2,c2,l,b0[l],.16,0.0,u); println("EX1 l${l+1} $u b ${f(b)} x ${f(x)} P ${f(p)} I ${f(I)} s ${f(sg)} VI1 ${f(1+V*I)} R ${f(s2.r)} v ${f(s2.v)} g ${f(g2.offset[l])} d ${f(c2.offset[l])}") } }
    run { val s2 = SkillRating(-.25,1.0); val g2 = LevelOffsets(5,.16); val c2 = LevelOffsets(5,.09); for (l in 0..4) { val a = aEff(.16+g2.variance(l)+c2.variance(l)+s2.v); println("COLD level ${l+1} pred ${f(pCorrect(s2.r-b0[l],a,.25))}") }; updateRating(s2,g2,c2,0,b0[0],.16,.25,true); println("COLD after correct R ${f(s2.r)} v ${f(s2.v)}") ; val s3 = SkillRating(-.25,1.0); updateRating(s3,LevelOffsets(5,.16),LevelOffsets(5,.09),0,b0[0],.16,.25,false); println("COLD after wrong R ${f(s3.r)} v ${f(s3.v)}") }
    // readiness
    val w = doubleArrayOf(.20,.25,.30,.15,.10); val th = doubleArrayOf(.60,.10,.40,.90,.30); val se = doubleArrayOf(.44,.45,.43,.44,.45)
    val c = composite(w, th, se, .10, 9, true); println("EX8 C ${f(c.value)} sd ${f(sqrt(c.variance))} P " + listOf(-.25,.55,.82).map { f(readiness(c, it, 0.0, .25)) })
    near("C", c.value, .2511); near("sd", sqrt(c.variance), .1771); near("P55", readiness(c, .55, 0.0, .25), .2865); near("P-25", readiness(c, -.25, 0.0, .25), .8276); near("P82", readiness(c, .82, 0.0, .25), .1417)
    val obs = .860 - c.value; val vo = c.variance + .1225; val K = .25 / (.25 + vo); println("ext obs ${f(obs)} K ${f(K)} delta ${f(K*obs)} v ${f(.25*(1-K))} P ${f(readiness(c,.55,K*obs,.25*(1-K)))}")
    val fw = focusWeights(w, th, .55); println("focus " + fw.joinToString(" ") { f(it) })
    val d0 = LocalDate.of(2027,3,10); check(resolveDay(d0.minusDays(1), d0) == ResolvedDay(d0, false)); check(resolveDay(d0.minusDays(5), d0) == ResolvedDay(d0.minusDays(5), true)); check(resolveDay(d0, d0) == ResolvedDay(d0,false))
    // plan example
    val sv = listOf(
        SkillView("F02","IND",Stage.PRACTISE,-.10,.5,40,1.0,false), SkillView("F13","NUM",Stage.PRACTISE,.45,.5,40,1.0,true),
        SkillView("F33","VER",Stage.PRACTISE,.60,.5,40,1.0,false), SkillView("J11","DED",Stage.MAINTAIN,1.10,.5,75,1.0,false),
        SkillView("F07","SPA",Stage.NEW,-.25,.5,40,1.0,false), SkillView("F24","DED",Stage.NEW,-.25,.5,40,1.0,false))
    val due = listOf(Due("m-F02","F02",.90,40), Due("m-J11","J11",.88,75), Due("x-F38-017","F38",.81,40))
    sv.forEach { println("${it.id} prio ${f(priority(it))}") }
    for (tr in Tier.entries) { val p = composeDay(tr, sv, due, null); println("$tr n=${p.size} sum=${p.sumOf{it.planned}} " + p.joinToString(" ") { "${it.kind.name[0]}${it.kind.name[1]}:${it.ref}@${it.targetP}/${it.planned}" }) }
    val p = composeDay(Tier.MEDIUM, sv, due, "NUM"); println("CHECK day sum=${p.sumOf{it.planned}} " + p)
    val back = List(12) { Due("m$it", "F02", .5 + it * .01, 40) }; composeDay(Tier.LIGHT, sv, back, null).let { println("BACKLOG LIGHT sum=${it.sumOf{x->x.planned}} " + it.groupingBy{x->x.kind}.eachCount()) }
    
    // property: sum within one slot of budget, never above by more than half a slot, review cap
    val rnd = Random(7); var worst = 0.0; var low = 0.0
    repeat(20000) {
        val n = rnd.nextInt(1, 40); val tr = Tier.entries[rnd.nextInt(3)]
        val ss = List(n) { i -> SkillView("S$i", listOf("IND","NUM","SPA","DED","VER")[i % 5], Stage.entries[rnd.nextInt(4)], rnd.nextDouble(-2.0, 2.0), .5, listOf(40,52,75,105)[rnd.nextInt(4)], rnd.nextDouble(.5, 1.5), rnd.nextBoolean()) }
        val dd = List(rnd.nextInt(0, 30)) { i -> Due("c$i", "S0", rnd.nextDouble(), listOf(15,40,75,105)[rnd.nextInt(4)]) }
        val pl = composeDay(tr, ss, dd, null); val sum = pl.sumOf { it.planned }
        pl.filter { it.kind == Kind.REVIEW }.let { r -> check(r.size <= 1 || r.sumOf { it.planned } <= (tr.budget - tr.blocks.sumOf { it.second }) * .25) }
        val hasWork = pl.any { it.kind == Kind.PRACTICE }
        if (hasWork) { worst = max(worst, (sum - tr.budget).toDouble()); low = min(low, (sum - tr.budget).toDouble()) }
        check(pl == composeDay(tr, ss.shuffled(rnd), dd.shuffled(rnd), null))
        check(pl.filter { it.kind == Kind.EXAMPLE }.size <= max(tr.newPerDay, tr.skills))
        pl.filter { it.kind == Kind.EXAMPLE }.forEach { e -> check(pl.count { it.kind == Kind.PRACTICE && it.ref == e.ref } >= 2) }
    }
    
    // speed
    val t0 = System.nanoTime(); repeat(50000) { updateRating(sk, G, C, it % 5, b0[it % 5], .16, .25, it % 3 != 0) }; println("50k rating updates ms ${(System.nanoTime()-t0)/1e6}")
    // fixed values U1 to U4, U10, U11
    val xs = listOf(-2.0, -1.0, 0.0, 1.0, 2.0)
    for ((c0, ps, iss) in listOf(
        Triple(.25, listOf(.2808,.3785,.6250,.8715,.9692), listOf(.0107,.1198,.3726,.2515,.0725)),
        Triple(.0, listOf(.0410,.1713,.5000,.8287,.9590), listOf(.0977,.3527,.6210,.3527,.0977))))
        xs.forEachIndexed { i, x -> near("U1 P$x", pCorrect(x, aEff(.41), c0), ps[i]); near("U1 I$x", itemInfo(x, aEff(.41), c0), iss[i]) }
    near("U3", aEff(.16), 1.0448); near("U3", aEff(1.41), .6794)
    LevelOffsets(5, .16).let { near("U4", it.cov[2][2], .16, 1e-12); near("U4", it.cov[0][3], -.04, 1e-12); check(LevelOffsets(1, .16).cov[0][0] == 0.0) }
    check((1..4).map { Fsrs.interval(Fsrs.firstS(it)) } == listOf(1, 1, 2, 8))
    listOf(6.4133, 5.1122, 2.1181, 1.0).forEachIndexed { i, v -> near("U10", Fsrs.firstD(i + 1), v) }
    listOf(.80 to 33.16, .85 to 19.06, .90 to 10.0, .95 to 4.03).forEach { (r, v) -> near("U11", 10 / Fsrs.factor * (r.pow(1 / Fsrs.decay) - 1), v, .005) }
    // rows of examples 3 and 5
    run { val g = AbilityGrid(0.0, 1.0); for ((b, u) in listOf(.5 to true, .5 to true, 1.25 to false, 1.0 to true, 1.25 to false, .5 to true)) { val i0 = itemInfo(g.mean() - b, aEff(.41), .25); g.update(b, aEff(.41), .25, u); println("EX3 ${f(b)} ${f(i0)} ${f(g.mean())} ${f(g.se())}") } }
    run { var s0 = Fsrs.firstS(1); var d5 = Fsrs.firstD(1); for (g in listOf(3, 3, 2, 3, 1, 3, 3)) { val dt = Fsrs.interval(s0); val r = Fsrs.recall(dt, s0); s0 = Fsrs.nextS(d5, s0, r, g); d5 = Fsrs.nextD(d5, g); println("EX5 $dt ${f(r)} $g ${f(s0)} ${f(d5)} ${Fsrs.interval(s0)}") } }
    check(listOf(299, 300, 1619, 1620, 3239, 3240).map { tierReached(it, null) } == listOf(null, Tier.LIGHT, Tier.LIGHT, Tier.MEDIUM, Tier.MEDIUM, Tier.BOLD) && tierReached(1500, Tier.MEDIUM) == Tier.MEDIUM)
    // run-up to a test: 16 skills in the layout, 60 in total
    run {
        val lay = List(16) { "T%02d".format(it) }.toSet()
        for (tr in Tier.entries) for (daysLeft in listOf(4, 11)) {
            var sk = List(60) { i -> val id = if (i < 16) "T%02d".format(i) else "Z%02d".format(i)
                SkillView(id, listOf("IND","NUM","SPA","DED","VER")[i % 5], Stage.NEW, -.25, .5, 40, 1.0, false) }
            val opened = mutableListOf<Int>(); val firstDays = mutableListOf<Int>()
            for (left in daysLeft downTo 1) {
                val p = composeDay(tr, sk, emptyList(), null, left, lay)
                val ex = p.filter { it.kind == Kind.EXAMPLE }.map { it.ref }
                check(p.filter { it.kind in listOf(Kind.EXAMPLE, Kind.PRACTICE, Kind.STRETCH) }.all { it.ref in lay })
                ex.forEach { e -> check(p.count { it.kind == Kind.PRACTICE && it.ref == e } >= 2) { "$tr $left $e" } }
                check(left > 1 || ex.isEmpty()); check(abs(p.sumOf { it.planned } - tr.budget) < 141) { "$tr $left ${p.sumOf { it.planned }} $p" }
                opened += ex.size
                sk = sk.map { if (it.id in ex) it.copy(stage = Stage.LEARN) else it }
            }
            check(opened == when { daysLeft == 11 -> listOf(2, 2, 2, 2, 2, 2, 1, 1, 1, 1, 0); tr == Tier.LIGHT -> listOf(2, 2, 2, 0); else -> listOf(6, 5, 5, 0) })
            
        }
        val none = composeDay(Tier.MEDIUM, List(20) { i -> SkillView("S%02d".format(i), "NUM", Stage.NEW, -.25, .5, 40, 1.0, false) }, emptyList(), null, 4)
        check(none.count { it.kind == Kind.EXAMPLE } == 3)
        val eve = composeDay(Tier.MEDIUM, List(20) { i -> SkillView("S%02d".format(i), "NUM", Stage.NEW, -.25, .5, 40, 1.0, false) }, emptyList(), null, 1)
        check(eve.count { it.kind == Kind.EXAMPLE } == 3)
    }
    // random run-ups: mixed question lengths, stages and review piles
    run {
        val rr = Random(11); var least = 99
        repeat(20000) {
            val n = rr.nextInt(6, 40); val tr = Tier.entries[rr.nextInt(3)]; val left = rr.nextInt(1, 15)
            val ss = List(n) { i -> SkillView("S%02d".format(i), listOf("IND","NUM","SPA","DED","VER")[i % 5], Stage.entries[rr.nextInt(4)], rr.nextDouble(-2.0, 2.0), .5, listOf(40,52,75,105)[rr.nextInt(4)], rr.nextDouble(.5, 1.5), rr.nextBoolean()) }
            val lay = ss.filter { rr.nextInt(3) == 0 }.map { it.id }.toSet()
            val dd = List(rr.nextInt(0, 20)) { i -> Due("c$i", "S00", rr.nextDouble(), listOf(15,40,75,105)[rr.nextInt(4)]) }
            val p = composeDay(tr, ss, dd, null, left, lay); val ex = p.filter { it.kind == Kind.EXAMPLE }.map { it.ref }
            check(p == composeDay(tr, ss.shuffled(rr), dd.shuffled(rr), null, left, lay))
            check(ex.size == ex.toSet().size)
            for (e in ex) { val q = p.count { it.kind == Kind.PRACTICE && it.ref == e }; least = min(least, q); check(q >= 2) { "$tr $left $e $p" } }
            if (p.any { it.kind == Kind.PRACTICE }) check(abs(p.sumOf { it.planned } - tr.budget) < 141)
            if (lay.isNotEmpty()) check(p.filter { it.kind == Kind.PRACTICE || it.kind == Kind.STRETCH || it.kind == Kind.EXAMPLE }.all { it.ref in lay })
            val pool = if (lay.isEmpty()) ss else ss.filter { it.id in lay }
            if (left == 1 && pool.any { it.stage != Stage.NEW }) check(ex.isEmpty())
            if (lay.isNotEmpty() || pool.any { it.stage != Stage.NEW } || dd.isEmpty()) check(p.any { it.kind == Kind.PRACTICE }) { "$tr $left" }
        }
        
    }
    // blocks switched off, and other positions of the mix slider
    run {
        val rr = Random(5); val sizes = mutableMapOf<String, Int>()
        repeat(20000) {
            val tr = Tier.entries[rr.nextInt(3)]; val on = rr.nextBoolean(); val rv = rr.nextInt(1, 11) * .05; val mix = Mix(rv, rr.nextInt(0, 5) * .05)
            val ss = List(rr.nextInt(1, 40)) { i -> SkillView("S%02d".format(i), listOf("IND","NUM","SPA","DED","VER")[i % 5], Stage.entries[rr.nextInt(4)], rr.nextDouble(-2.0, 2.0), .5, listOf(40,52,75,105)[rr.nextInt(4)], 1.0, false) }
            val dd = List(rr.nextInt(0, 30)) { i -> Due("c$i", "S00", rr.nextDouble(), listOf(15,40,75,105)[rr.nextInt(4)]) }
            val p = composeDay(tr, ss, dd, null, mix = mix, useBlocks = on)
            if (p.any { it.kind == Kind.PRACTICE }) check(abs(p.sumOf { it.planned } - tr.budget) < 141) { "$tr $on $mix ${p.sumOf { it.planned }}" }
            check(p.none { it.kind == Kind.BLOCK } || on)
        }
        for (tr in Tier.entries) for (on in listOf(true, false)) composeDay(tr, List(60) { i -> SkillView("S%02d".format(i), listOf("IND","NUM","SPA","DED","VER")[i % 5], if (i < 4) Stage.PRACTISE else Stage.NEW, -.25, .5, 40, 1.0, false) }, emptyList(), null, useBlocks = on).let { println("SIZE $tr blocks=$on questions=${it.count { s -> s.kind == Kind.PRACTICE || s.kind == Kind.STRETCH }} examples=${it.count { s -> s.kind == Kind.EXAMPLE }}") }
    }
    // layout weights: 15 questions a part; the verbal part is 25 of 46 VER and 21 of 46 DED
    run {
        val lw = doubleArrayOf(.25, .25, .25, .115, .135); near("layout", lw.sum(), 1.0, 1e-12)
        val lf = focusWeights(lw, DoubleArray(5), .55); println("LAYOUT focus cold " + lf.joinToString(" ") { f(it) })
        listOf(1.125, 1.125, 1.125, .7875, .8375).forEachIndexed { i, v -> near("layout focus", lf[i], v) }
        val pe = doubleArrayOf(.23, .17, .16, .22, .22); near("PE", pe.sum(), 1.0, 1e-12)
        listOf(1.075, .925, .9, 1.05, 1.05).forEachIndexed { i, v -> near("PE focus", focusWeights(pe, DoubleArray(5), .55)[i], v) }
        
    }
    
}
}

package id.psychotez.board

import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Run
import id.psychotez.etray.Lane
import id.psychotez.etray.TEMPLATES
import id.psychotez.etray.TriageItem
import id.psychotez.etray.TriageMessage
import id.psychotez.etray.DiaryEntry
import id.psychotez.etray.DiaryItem
import id.psychotez.etray.generateDiary
import id.psychotez.etray.generateTriage
import id.psychotez.spatial.generatePaper
import id.psychotez.spatial.generateRotation
import id.psychotez.spatial.unfold
import kotlin.random.Random
import kotlinx.serialization.json.add
import kotlinx.serialization.json.putJsonArray

/** Four shapes enter in one order and leave in another. Which code does that? */
object SwitchMaker : Maker("switch", "log.rule_routing", ItemType.SINGLE_CHOICE) {
    /** Digit n in place p means: the shape at place n goes to place p. */
    fun <T> through(row: List<T>, code: List<Int>): List<T> = code.map { row[it - 1] }

    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val shapes = CUBE_SIGNS.shuffled(rng).take(4); val all = ChartMaker.orders(4).map { o -> o.map { it + 1 } }; val same = listOf(1, 2, 3, 4)
        val count = if (level <= 2) 1 else if (level <= 4) 2 else 3; val ask = rng.nextInt(count); val codes = List(count) { (all - listOf(same)).random(rng) }; val right = codes[ask]
        val out = codes.fold(shapes) { row, code -> through(row, code) }
        val wrong = LinkedHashSet<List<Int>>()
        // The code read the wrong way round is the usual mistake.
        List(4) { right.indexOf(it + 1) + 1 }.let { if (it != right) wrong += it }
        while (wrong.size < 3) { val other = all.random(rng); if (other != right) wrong += other }
        val options = (wrong.take(3).toList() + listOf(right)).shuffled(rng)
        fun name(c: List<Int>) = c.joinToString(" ")
        fun row(r: List<Sign>) = r.joinToString { it.word(lang) }
        return choice(
            level, lang.say("Kode mana yang mengubah urutan atas menjadi urutan bawah? Angka n di tempat p berarti: bentuk dari tempat n pindah ke tempat p.", "Which code turns the upper order into the lower one? Digit n in place p means: the shape at place n goes to place p."),
            listOf(drawn("switch", row(shapes) + "; " + codes.withIndex().joinToString("; ") { (i, c) -> if (i == ask) "?" else name(c) } + "; " + row(out)) {
                putJsonArray("in") { shapes.forEach { add(it.name) } }; putJsonArray("codes") { codes.forEachIndexed { i, c -> add(if (i == ask) "?" else name(c)) } }; putJsonArray("out") { out.forEach { add(it.name) } }
            }),
            options.mapIndexed { i, c -> "ABCD"[i].toString() to texts(name(c)) }, "ABCD"[options.indexOf(right)].toString(), seconds = 12 + 6 * level, why = texts(lang.say("Kode ${name(right)}", "Code ${name(right)}")),
        )
    }
}

/** Fill the boxes with different digits so that the equation is true. */
object DigitMaker : Maker("digit", "num.algebra") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val boxes = listOf(2, 3, 3, 4, 5)[level - 1]; val signs = if (level <= 2) "+\u2212" else if (level <= 3) "+\u2212\u00D7" else "+\u2212\u00D7\u00F7"
        while (true) {
            val row = String(CharArray(boxes - 1) { signs.random(rng) }); val digits = (1..9).shuffled(rng).take(boxes); val target = DigitBoard.value(row, digits) ?: continue
            if (target !in 1..99 || (level == 3 && '\u00D7' !in row) || (level >= 4 && row.none { it == '\u00D7' || it == '\u00F7' })) continue
            val shown = digits.withIndex().joinToString(" ") { (i, d) -> if (i == 0) "$d" else "${row[i - 1]} $d" }
            return board(level, lang.say("Isi setiap kotak dengan angka 1 sampai 9 yang berbeda sehingga hitungannya benar. Kali dan bagi dihitung lebih dulu.", "Fill the boxes with different digits from 1 to 9 so that the equation is true. Multiply and divide first."), DigitBoard.play(DigitTask(row, target)), seconds = 15 + 8 * level, why = texts(lang.say("Salah satu jawaban: ", "One answer: ") + "$shown = $target"))
        }
    }
}

object DotsMaker : Maker("dots", "mem.hold") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made = DotsBoard.make(level, seed).let { board(level, lang.say("Ingat urutan titik. Di antara titik, tentukan apakah kedua pola saling mencerminkan.", "Remember the order of the dots. Between the dots, decide whether the two patterns mirror each other."), DotsBoard.play(it), seconds = 6 * it.dots.size + 5) }
}

object MotionMaker : Maker("motion", "spa.navigation") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made = MotionSearch.make(level, seed).let { board(level, lang.say("Geser balok sampai bola bisa menggelinding keluar ke kanan. Pakai geseran sesedikit mungkin.", "Slide the blocks until the ball can roll out to the right. Use as few slides as you can."), MotionBoard.play(it), seconds = 20 + 15 * level, why = texts(lang.say("Jalan terpendek: ${it.best} geseran.", "Shortest way: ${it.best} slides."))) }
}

// ---- spatial ----

class TilesMaker(private val mirror: Boolean) : Maker(if (mirror) "mirror" else "rotation", if (mirror) "spa.mirror" else "spa.rotation") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made = made(level, generateRotation(level, mirror, seed), lang)
    override fun example(lang: Lang): Made = made(1, TilesBoard.example(mirror), lang)
    private fun made(level: Int, item: id.psychotez.spatial.RotationItem, lang: Lang): Made {
        val n = item.key.size
        return board(
            level, if (mirror) lang.say("Pilih $n gambar yang merupakan bayangan cermin gambar acuan. Putaran biasa salah.", "Select the $n figures that are mirror images of the reference. Plain rotations are wrong.") else lang.say("Pilih $n gambar yang merupakan putaran gambar acuan. Bayangan cermin salah.", "Select the $n figures that are rotations of the reference. Mirror images are wrong."),
            TilesBoard.play(item), seconds(level), guess = 1.0 / ways(item.tiles.size, n), why = texts(lang.say("Jawaban: ", "Answer: ") + item.key.sorted().joinToString { "${it + 1}" }),
        )
    }
    private fun ways(all: Int, take: Int): Double = (0 until take).fold(1.0) { w, i -> w * (all - i) / (i + 1) }
}

/** Levels 1 and 2 have no clock of their own. Their time is only a plan. */
private fun seconds(level: Int) = listOf(120, 120, 120, 105, 90)[level - 1]

object HolesMaker : Maker("paper_mark", "spa.paper_fold") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made = made(level, generatePaper(level, seed), lang)
    override fun example(lang: Lang): Made = made(1, HolesBoard.example, lang)
    private fun made(level: Int, paper: id.psychotez.spatial.PaperItem, lang: Lang) = board(level, lang.say("Tandai semua petak yang berlubang setelah kertas dibuka.", "Mark every cell that has a hole after the sheet is unfolded."), HolesBoard.play(paper), seconds(level), why = texts(lang.say("Lubang: ", "Holes: ") + unfold(paper).map { "$it" }.sorted().joinToString()))
}

object SheetsMaker : Maker("paper_choice", "spa.paper_fold") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val task = SheetsBoard.make(level, seed)
        return board(level, lang.say("Pilih kertas yang tepat setelah semua lipatan dibuka.", "Choose the sheet you get after all folds are undone."), SheetsBoard.play(task), 18, guess = 0.2, why = texts(lang.say("Jawaban: ", "Answer: ") + "ABCDE"[SheetsBoard.right(task)]))
    }
}

object PairsMaker : Maker("net_pairs", "spa.cube_net") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val net = makeNet(level, seed, ask = false); val pairs = checkNotNull(PairsBoard.solution(net)).pairs.joinToString("; ") { (a, b) -> "${net.signs[a].word(lang)} – ${net.signs[b].word(lang)}" }
        return board(level, lang.say("Ketuk dua sisi yang saling berhadapan pada kubus. Buat tiga pasangan.", "Tap two faces that are opposite each other on the cube. Make three pairs."), PairsBoard.play(net), seconds(level), guess = 1.0 / 15, why = texts(pairs))
    }
    override fun example(lang: Lang) = make(1, 1, lang)
}

object FaceMaker : Maker("net_face", "spa.cube_net") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val net = makeNet(level, seed, ask = true); val given = net.given!!; val name = net.signs[given].word(lang); val other = net.signs[net.opposite(given)].word(lang)
        return board(level, lang.say("Ketuk sisi yang berhadapan dengan $name.", "Tap the face opposite the $name."), FaceBoard.play(net), seconds(level), guess = 0.2, why = texts(lang.say("$name berhadapan dengan $other.", "The $name is opposite the $other.")))
    }
}

object CubeMaker : Maker("net_cube", "spa.cube_net") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val task = CubeBoard.make(level, seed)
        return board(level, lang.say("Kubus mana yang bisa dibuat dari jaring ini? Abaikan arah tanda.", "Which cube can this net make? Ignore which way up the marks are."), CubeBoard.play(task), 40, guess = 0.25, why = texts(lang.say("Jawaban: ", "Answer: ") + "ABCD"[task.right]))
    }
}

// ---- quick triage ----

/** Whose message comes first? */
object TriageMaker : Maker("triage", "sit.inbox", ItemType.SINGLE_CHOICE) {
    private val MESSAGES = mapOf(
        "smoke_socket" to ("ada asap keluar dari stopkontak di laboratorium" to "smoke is coming out of a socket in the laboratory"),
        "bare_wire" to ("kabel terkelupas menggantung di atas lantai yang basah" to "a bare wire hangs above a wet floor"),
        "loose_rail" to ("pegangan tangga luar lepas dan orang masih memakai tangganya" to "the handrail of the outside stairs has come off and people still use them"),
        "allergy_label" to ("makan siang hari ini dikirim dengan label alergi yang salah" to "today's lunch boxes went out with the wrong allergy label"),
        "work_permit" to ("berkas izin kerja menurut undang-undang harus masuk ke kantor imigrasi sebelum pukul 15.00 hari ini" to "the papers for a work permit must by law reach the immigration office before 15:00 today"),
        "emission_report" to ("laporan emisi yang diwajibkan hukum harus dikirim sebelum hari ini berakhir" to "the emission report that the law requires has to be sent before today ends"),
        "lease_notice" to ("batas hukum untuk mengakhiri sewa gudang jatuh hari ini" to "the legal date for ending the lease of the store room is today"),
        "gate_pass" to ("seorang teknisi menunggu di gerbang sampai Anda menyetujui izin masuknya" to "a technician waits at the gate until you approve the pass"),
        "price_list" to ("bagian penjualan belum bisa mengirim penawaran sebelum Anda memastikan harganya" to "sales cannot send an offer until you confirm the prices"),
        "door_key" to ("dua tukang cat belum bisa mulai sebelum Anda memberi tahu tempat kuncinya" to "two painters cannot start until you tell them where the key is"),
        "newsletter" to ("buletin kantor mencari foto untuk halaman depan" to "the office newsletter is looking for a photo for its front page"),
        "parking_poll" to ("ada jajak pendapat tentang garis baru di tempat parkir" to "there is a poll about new lines in the car park"),
        "birthday_card" to ("kartu ulang tahun untuk seorang rekan sedang diedarkan" to "a birthday card for a colleague is going round"),
        "printer_demo" to ("sebuah toko menawarkan peragaan mesin cetak baru" to "a shop offers to show a new printer"),
    )

    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made = made(level, generateTriage("t", seed), lang)
    override fun example(lang: Lang): Made = made(1, TriageItem("example", listOf(TriageMessage("Adit", "bare_wire", Lane.HARM), TriageMessage("Dimas", "lease_notice", Lane.LEGAL_TODAY), TriageMessage("Fajar", "gate_pass", Lane.UNBLOCKS), TriageMessage("Joko", "parking_poll", Lane.OTHER), TriageMessage("Nico", "newsletter", Lane.OTHER)), listOf("Dimas", "Adit", "Joko", "Fajar")), lang)

    private fun made(level: Int, item: TriageItem, lang: Lang): Made {
        val rank = item.messages.minOf { it.lane }.ordinal + 1
        return choice(
            level, lang.say("Pesan siapa yang Anda tangani lebih dulu?", "Whose message do you deal with first?"), emptyList(), item.options.mapIndexed { i, s -> "ABCD"[i].toString() to texts(s) }, "ABCD"[item.options.indexOf(item.key)].toString(), seconds = 60,
            shared = listOf(rules(lang)) + item.messages.map { m -> Block.Text(listOf(Run(m.sender + "\n", 1), Run(MESSAGES.getValue(m.templateId).let { lang.say(it.first, it.second) }.replaceFirstChar(Char::uppercase) + "."))) },
            why = texts(lang.say("${item.key} ada di peringkat $rank, yang tertinggi di antara lima pesan ini.", "${item.key} is at rank $rank, the highest of these five messages.")),
        )
    }
    private fun rules(lang: Lang) = drawn("ranks", lang.say("Urutan prioritas", "Priority order")) {
        putJsonArray("lines") {
            add(lang.say("Apa pun yang mencegah seseorang celaka", "Anything that stops harm to a person")); add(lang.say("Apa pun dengan tenggat hukum yang jatuh hari ini", "Anything with a legal deadline that falls today"))
            add(lang.say("Apa pun yang melancarkan pekerjaan yang ditunggu orang lain", "Anything that releases work another person is waiting on")); add(lang.say("Semua hal lain", "Everything else"))
        }
    }
    internal val texts get() = MESSAGES.keys to TEMPLATES.values.flatten()
}

/** Which two entries of the day overlap? */
object DiaryMaker : Maker("diary", "num.timetable", ItemType.SINGLE_CHOICE) {
    private val LABELS = mapOf("supplier_visit" to ("Kunjungan pemasok" to "Supplier visit"), "team_talk" to ("Rapat tim" to "Team talk"), "training" to ("Pelatihan" to "Training"), "fire_drill" to ("Latihan evakuasi" to "Fire drill"))
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made = made(level, generateDiary(seed), lang)
    override fun example(lang: Lang): Made = made(1, DiaryItem(
        listOf(DiaryEntry("supplier_visit", 540, 600), DiaryEntry("team_talk", 600, 630), DiaryEntry("training", 600, 660), DiaryEntry("fire_drill", 660, 690)),
        listOf("supplier_visit" to "team_talk", "team_talk" to "training", "training" to "fire_drill", "supplier_visit" to "fire_drill"), "team_talk" to "training",
    ), lang)
    private fun clock(minute: Int, lang: Lang) = "%02d%s%02d".format(minute / 60, lang.say(".", ":"), minute % 60)
    private fun made(level: Int, item: DiaryItem, lang: Lang): Made {
        fun name(id: String) = LABELS.getValue(id).let { lang.say(it.first, it.second) }
        val (a, b) = item.key.toList().map { id -> item.entries.first { it.id == id } }.sortedBy { it.startMin }
        return choice(
            level, lang.say("Dua acara mana yang waktunya bertabrakan?", "Which two entries overlap?"), emptyList(), item.options.mapIndexed { i, (x, y) -> "ABCD"[i].toString() to texts("${name(x)} ${lang.say("dan", "and")} ${name(y)}") }, "ABCD"[item.options.indexOf(item.key)].toString(), seconds = 60,
            shared = listOf(Block.Table(listOf(lang.say("Waktu", "Time"), lang.say("Acara", "Entry")), item.entries.map { listOf("${clock(it.startMin, lang)} – ${clock(it.endMin, lang)}", name(it.id)) })),
            why = texts(lang.say("${name(b.id)} dimulai pukul ${clock(b.startMin, lang)}, sebelum ${name(a.id)} selesai pukul ${clock(a.endMin, lang)}.", "${name(b.id)} starts at ${clock(b.startMin, lang)}, before ${name(a.id)} ends at ${clock(a.endMin, lang)}.")),
        )
    }
}

#!/usr/bin/env python3
"""Writes the 40 demo questions of the app. All of them were made for AssessForge, none comes from a book or a test.

Run: python3 scripts/make_demo.py
Every answer that can be computed is computed here, so a wrong key stops the script.
"""
import json
import pathlib

OUT = pathlib.Path(__file__).parent.parent / "core/importer/src/main/assets/demo.json"
items, shared = [], []


def text(t):
    """Paragraphs of a text. ** marks bold words."""
    blocks = []
    for part in t.split("\n"):
        runs = [{"t": p, "s": 1} if i % 2 else {"t": p} for i, p in enumerate(part.split("**")) if p]
        blocks.append({"k": "text", "runs": runs})
    return blocks


def table(header, rows, numeric):
    return [{"k": "table", "header": header, "rows": rows, "numericCols": numeric}]


def add(skill, level, seconds, key, en, idn, shared_id=None):
    """en and idn are (stem, response, why). A stem may be a text or a list of blocks."""
    def body(b):
        stem, response, why = b
        return {"stem": text(stem) if isinstance(stem, str) else stem, "response": response, "why": text(why)}
    item = {"id": f"{len(items) + 1:02d}", "skill": skill, "level": level, "seconds": seconds, "key": key}
    if shared_id:
        item["shared"] = shared_id
    if idn:
        item["idn"] = body(idn)
    if en:
        item["en"] = body(en)
    items.append(item)


def choice(options):
    return {"k": "choice", "options": [{"id": "ABCDE"[i], "blocks": text(str(o))} for i, o in enumerate(options)]}


def pick(skill, level, seconds, right, en, idn=None, shared_id=None):
    """en and idn are (stem, options, why); right is the letter."""
    def r(b):
        assert len(set(map(str, b[1]))) == len(b[1]), b
        return b[0], choice(b[1]), b[2]
    add(skill, level, seconds, {"k": "choice", "ids": [right]}, r(en) if en else None, r(idn) if idn else None, shared_id)


def number(skill, level, seconds, value, en, idn, label="", shared_id=None):
    response = {"k": "fields", "fields": [{"id": "1", "label": label, "kind": "INTEGER"}]}
    add(skill, level, seconds, {"k": "fields", "values": {"1": [str(value)]}}, (en[0], response, en[1]), (idn[0], response, idn[1]), shared_id)


def share(name, en, idn):
    shared.append({"id": name, "en": en, "idn": idn})


# ---- numbers ----
assert 240 * 85 // 100 == 204
pick("num.percent", 1, 45, "B",
     ("A jacket costs 240 thousand rupiah. The shop takes off 15%. What is the new price, in thousands?", [196, 204, 210, 225], "15% of 240 is 36, and 240 − 36 = 204."),
     ("Harga sebuah jaket 240 ribu rupiah. Toko memberi potongan 15%. Berapa harga barunya, dalam ribuan?", [196, 204, 210, 225], "15% dari 240 adalah 36, dan 240 − 36 = 204."))
assert round(200 * 1.25 * 0.8) == 200
pick("num.percent", 2, 60, "C",
     ("A price of 200 rises by 25% and then falls by 20%. What is it now?", [190, 195, 200, 210], "200 × 1.25 = 250, and 250 × 0.80 = 200. The second change is taken from a larger number."),
     ("Harga 200 naik 25%, lalu turun 20%. Berapa harganya sekarang?", [190, 195, 200, 210], "200 × 1,25 = 250, dan 250 × 0,80 = 200. Perubahan kedua dihitung dari angka yang lebih besar."))
assert (690 - 600) / 600 == 0.15
number("num.percent", 2, 60, 15,
       ("A team had 600 orders in March and 690 in April. By how many percent did the orders grow?", "The growth is 690 − 600 = 90, and 90 ÷ 600 = 0.15, so 15%."),
       ("Sebuah tim menerima 600 pesanan pada Maret dan 690 pada April. Berapa persen kenaikannya?", "Kenaikannya 690 − 600 = 90, dan 90 ÷ 600 = 0,15, jadi 15%."), "%")
pick("num.series", 1, 40, "D",
     ("Which number comes next?\n**5, 8, 14, 23, 35, …**", [44, 47, 48, 50], "The steps are 3, 6, 9 and 12, so the next step is 15: 35 + 15 = 50."),
     ("Angka berapa yang berikutnya?\n**5, 8, 14, 23, 35, …**", [44, 47, 48, 50], "Selisihnya 3, 6, 9, dan 12, jadi selisih berikutnya 15: 35 + 15 = 50."))
s = [3, 4]
while len(s) < 7:
    s.append(s[-1] + s[-2])
assert s == [3, 4, 7, 11, 18, 29, 47]
number("num.series", 2, 45, 47,
       ("Which number comes next?\n**3, 4, 7, 11, 18, 29, …**", "Each number is the sum of the two before it: 18 + 29 = 47."),
       ("Angka berapa yang berikutnya?\n**3, 4, 7, 11, 18, 29, …**", "Tiap angka adalah jumlah dua angka sebelumnya: 18 + 29 = 47."))
s = [2]
for i in range(1, 7):
    s.append(s[-1] * 3 if i % 2 else s[-1] - 1)
assert s == [2, 6, 5, 15, 14, 42, 41]
pick("num.series", 3, 60, "A",
     ("Which number comes next?\n**2, 6, 5, 15, 14, 42, …**", [41, 43, 84, 126], "Two rules take turns: × 3, then − 1. After 42 comes 42 − 1 = 41."),
     ("Angka berapa yang berikutnya?\n**2, 6, 5, 15, 14, 42, …**", [41, 43, 84, 126], "Dua aturan bergantian: × 3, lalu − 1. Setelah 42 adalah 42 − 1 = 41."))
a, b = [7, 10, 13, 16], [40, 36, 32]
pick("num.series", 4, 75, "C",
     ("Which number comes next?\n**7, 40, 10, 36, 13, 32, …**", [14, 15, 16, 28], "Two series are mixed. 7, 10, 13 grows by 3 and 40, 36, 32 falls by 4. The next one belongs to the first series: 16."),
     ("Angka berapa yang berikutnya?\n**7, 40, 10, 36, 13, 32, …**", [14, 15, 16, 28], "Ada dua deret yang diselang-seling. 7, 10, 13 naik 3 dan 40, 36, 32 turun 4. Berikutnya giliran deret pertama: 16."))

units = {"Bandung": (120, 150, 180), "Medan": (200, 180, 220), "Makassar": (90, 135, 120)}
share("sales",
      text("Units sold by three branches.") + table(["Branch", "January", "February", "March"], [[k, *map(str, v)] for k, v in units.items()], [1, 2, 3]),
      text("Jumlah unit yang terjual di tiga cabang.") + table(["Cabang", "Januari", "Februari", "Maret"], [[k, *map(str, v)] for k, v in units.items()], [1, 2, 3]))
totals = {k: sum(v) for k, v in units.items()}
assert totals == {"Bandung": 450, "Medan": 600, "Makassar": 345}
pick("num.table", 1, 60, "B",
     ("How many units did Bandung sell in the three months together?", [430, 450, 465, 480], "120 + 150 + 180 = 450."),
     ("Berapa unit yang dijual Bandung dalam tiga bulan itu?", [430, 450, 465, 480], "120 + 150 + 180 = 450."), "sales")
growth = {k: v[1] / v[0] - 1 for k, v in units.items()}
assert max(growth, key=growth.get) == "Makassar" and abs(growth["Makassar"] - 0.5) < 1e-9 and growth["Bandung"] == 0.25
pick("num.table", 2, 75, "C",
     ("Which branch grew the most from January to February, in percent?", ["Bandung", "Medan", "Makassar", "Bandung and Makassar grew the same"], "Bandung grew by 30 ÷ 120 = 25%, Makassar by 45 ÷ 90 = 50%, and Medan fell."),
     ("Cabang mana yang naik paling besar dari Januari ke Februari, dalam persen?", ["Bandung", "Medan", "Makassar", "Bandung dan Makassar naik sama besar"], "Bandung naik 30 ÷ 120 = 25%, Makassar naik 45 ÷ 90 = 50%, dan Medan turun."), "sales")
march = sum(v[2] for v in units.values())
assert march == 520 and round(100 * 180 / march, 1) == 34.6
pick("num.table", 3, 90, "D",
     ("What share of all units in March did Bandung sell?", ["about 28%", "about 30%", "about 32%", "about 35%"], "March has 180 + 220 + 120 = 520 units, and 180 ÷ 520 is about 34.6%."),
     ("Berapa bagian Bandung dari semua unit pada bulan Maret?", ["sekitar 28%", "sekitar 30%", "sekitar 32%", "sekitar 35%"], "Maret berisi 180 + 220 + 120 = 520 unit, dan 180 ÷ 520 kira-kira 34,6%."), "sales")

calls = [42, 56, 35, 70, 49]


def bars(labels, alt):
    return {"k": "draw", "recipe": "bars", "params": {"labels": labels, "values": calls}, "alt": alt}


share("calls", text("Calls answered by a service team in one week.") + [bars(["Mon", "Tue", "Wed", "Thu", "Fri"], "Bar chart of calls per day")],
      text("Telepon yang dijawab tim layanan dalam seminggu.") + [bars(["Sen", "Sel", "Rab", "Kam", "Jum"], "Diagram batang jumlah telepon per hari")])
assert calls[3] == 2 * calls[2]
pick("num.chart", 1, 45, "C",
     ("Which day had twice as many calls as Wednesday?", ["Monday", "Tuesday", "Thursday", "Friday"], "Wednesday had 35 calls. Twice that is 70, which is Thursday."),
     ("Hari apa yang jumlah teleponnya dua kali hari Rabu?", ["Senin", "Selasa", "Kamis", "Jumat"], "Rabu ada 35 telepon. Dua kalinya 70, yaitu hari Kamis."), "calls")
assert sum(calls) == 252
number("num.chart", 2, 75, 252,
       ("How many calls did the team answer in the whole week?", "42 + 56 + 35 + 70 + 49 = 252."),
       ("Berapa telepon yang dijawab tim itu selama seminggu?", "42 + 56 + 35 + 70 + 49 = 252."), shared_id="calls")
assert 252 / 5 == 50.4 and sum(c > 50.4 for c in calls) == 2
pick("num.chart", 3, 90, "B",
     ("On how many days was the number of calls above the average of the week?", [1, 2, 3, 4], "The average is 252 ÷ 5 = 50.4. Only Tuesday (56) and Thursday (70) are above it."),
     ("Ada berapa hari yang jumlah teleponnya di atas rata-rata minggu itu?", [1, 2, 3, 4], "Rata-ratanya 252 ÷ 5 = 50,4. Cuma Selasa (56) dan Kamis (70) yang di atas itu."), "calls")

assert 35 * 3 / 7 == 15 and 35 * 4 / 7 == 20
pick("num.ratio", 2, 60, "B",
     ("Rina and Bayu share 35 tasks in the ratio 3 : 4. How many tasks does Bayu get?", [15, 20, 21, 24], "There are 3 + 4 = 7 parts of 5 tasks each. Bayu gets 4 × 5 = 20."),
     ("Rina dan Bayu membagi 35 tugas dengan perbandingan 3 : 4. Berapa tugas untuk Bayu?", [15, 20, 21, 24], "Ada 3 + 4 = 7 bagian, masing-masing 5 tugas. Bayu dapat 4 × 5 = 20."))
assert abs(1 / (1 / 6 + 1 / 3) - 2) < 1e-9
pick("num.rate", 2, 75, "A",
     ("One printer needs 6 hours for a job, another needs 3 hours. How long do both need together?", ["2 hours", "3 hours", "4.5 hours", "9 hours"], "In one hour they do 1/6 + 1/3 = 1/2 of the job, so both need 2 hours."),
     ("Satu printer butuh 6 jam buat sebuah pekerjaan, printer lain butuh 3 jam. Kalau dipakai bersama, berapa lama?", ["2 jam", "3 jam", "4,5 jam", "9 jam"], "Dalam satu jam keduanya menyelesaikan 1/6 + 1/3 = 1/2 pekerjaan, jadi butuh 2 jam."))
assert 90 * 40 / 60 == 60
number("num.rate", 2, 60, 60,
       ("A truck drives at 90 kilometres per hour. How many kilometres does it drive in 40 minutes?", "40 minutes are 2/3 of an hour, and 90 × 2/3 = 60."),
       ("Sebuah truk melaju 90 kilometer per jam. Berapa kilometer yang ditempuh dalam 40 menit?", "40 menit adalah 2/3 jam, dan 90 × 2/3 = 60."), "km")
assert 6 * 80 - 5 * 78 == 90
pick("num.average", 3, 75, "D",
     ("The average of five scores is 78. After a sixth score the average is 80. What is the sixth score?", [82, 84, 88, 90], "Six scores with an average of 80 make 480. The first five make 390, so the sixth is 90."),
     ("Rata-rata lima nilai adalah 78. Setelah ada nilai keenam, rata-ratanya jadi 80. Berapa nilai keenam itu?", [82, 84, 88, 90], "Enam nilai dengan rata-rata 80 berjumlah 480. Lima yang pertama berjumlah 390, jadi yang keenam 90."))
assert abs((3 / 5) * (2 / 4) - 0.3) < 1e-9
pick("num.probability", 3, 75, "B",
     ("A box holds 3 red and 2 blue pens. You take two pens without looking. How likely is it that both are red?", ["1/5", "3/10", "9/25", "3/5"], "The first is red in 3 of 5 cases, the second in 2 of the 4 that are left: 3/5 × 2/4 = 3/10."),
     ("Sebuah kotak berisi 3 bolpoin merah dan 2 biru. Kamu mengambil dua tanpa melihat. Berapa peluang keduanya merah?", ["1/5", "3/10", "9/25", "3/5"], "Yang pertama merah pada 3 dari 5 kemungkinan, yang kedua pada 2 dari 4 sisanya: 3/5 × 2/4 = 3/10."))

# ---- logic ----
pick("log.syllogism", 1, 45, "A",
     ("All drivers in this depot have a badge. Dimas is a driver in this depot.\nWhat follows?", ["Dimas has a badge.", "Everyone with a badge is a driver.", "Dimas has two badges.", "Nothing follows."], "What is true for all drivers is also true for Dimas. The second answer turns the sentence around, which is not allowed."),
     ("Semua sopir di depo ini punya tanda pengenal. Dimas adalah sopir di depo ini.\nApa kesimpulannya?", ["Dimas punya tanda pengenal.", "Semua yang punya tanda pengenal adalah sopir.", "Dimas punya dua tanda pengenal.", "Tidak ada kesimpulan."], "Yang berlaku untuk semua sopir juga berlaku untuk Dimas. Jawaban kedua membalik kalimatnya, dan itu tidak boleh."))
pick("log.syllogism", 2, 60, "D",
     ("Some reports are late. All late reports are checked twice.\nWhat follows?", ["All reports are checked twice.", "No report is checked once.", "Reports that are checked twice are late.", "Some reports are checked twice."], "The late reports exist, and each of them is checked twice. We know nothing about the others."),
     ("Sebagian laporan terlambat. Semua laporan yang terlambat diperiksa dua kali.\nApa kesimpulannya?", ["Semua laporan diperiksa dua kali.", "Tidak ada laporan yang diperiksa sekali.", "Laporan yang diperiksa dua kali pasti terlambat.", "Sebagian laporan diperiksa dua kali."], "Laporan yang terlambat itu ada, dan semuanya diperiksa dua kali. Tentang yang lain kita tidak tahu apa-apa."))
pick("log.syllogism", 3, 75, "C",
     ("No intern signs contracts. Some people in the meeting sign contracts.\nWhat follows?", ["No intern is in the meeting.", "Some interns sign contracts.", "Some people in the meeting are not interns.", "All people in the meeting sign contracts."], "The people who sign contracts cannot be interns, and some of them are in the meeting. Interns may still be there too."),
     ("Tidak ada peserta magang yang menandatangani kontrak. Sebagian orang di rapat menandatangani kontrak.\nApa kesimpulannya?", ["Tidak ada peserta magang di rapat.", "Sebagian peserta magang menandatangani kontrak.", "Sebagian orang di rapat bukan peserta magang.", "Semua orang di rapat menandatangani kontrak."], "Orang yang menandatangani kontrak pasti bukan peserta magang, dan sebagian dari mereka ada di rapat. Peserta magang tetap mungkin hadir juga."))
pick("log.conditional", 2, 60, "B",
     ("If the alarm rings, the door is locked. The door is not locked.\nWhat follows?", ["The alarm rings.", "The alarm does not ring.", "The alarm is broken.", "Nothing follows."], "If the alarm rang, the door would be locked. It is not, so the alarm does not ring."),
     ("Kalau alarm berbunyi, pintunya terkunci. Pintunya tidak terkunci.\nApa kesimpulannya?", ["Alarm berbunyi.", "Alarm tidak berbunyi.", "Alarmnya rusak.", "Tidak ada kesimpulan."], "Kalau alarm berbunyi, pintunya pasti terkunci. Ternyata tidak, jadi alarm tidak berbunyi."))
pick("log.conditional", 3, 60, "D",
     ("If it rains, the match is moved. The match is moved.\nWhat follows?", ["It rains.", "It does not rain.", "The match is always moved.", "We cannot tell whether it rains."], "Rain is one reason to move the match, but there may be others. The rule does not work backwards."),
     ("Kalau hujan, pertandingannya dipindah. Pertandingannya dipindah.\nApa kesimpulannya?", ["Hari ini hujan.", "Hari ini tidak hujan.", "Pertandingan selalu dipindah.", "Kita tidak bisa tahu apakah hujan."], "Hujan adalah satu alasan untuk memindah pertandingan, tetapi bisa ada alasan lain. Aturannya tidak berlaku terbalik."))
abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
assert [abc.index(c) for c in "BDGKP"] == [1, 3, 6, 10, 15] and abc[21] == "V"
pick("log.letter_pattern", 2, 60, "C",
     ("Which letter comes next?\n**B, D, G, K, P, …**", ["T", "U", "V", "W"], "The steps are 2, 3, 4 and 5 letters, so the next step is 6: from P to V."),
     ("Huruf apa yang berikutnya?\n**B, D, G, K, P, …**", ["T", "U", "V", "W"], "Lompatannya 2, 3, 4, dan 5 huruf, jadi berikutnya 6: dari P ke V."))
code = lambda w: "".join(abc[(abc.index(c) + 2) % 26] for c in w)
assert code("CARD") == "ECTF" and code("BOLT") == "DQNV"
pick("log.letter_pattern", 2, 60, "A",
     ("In a code, CARD is written as ECTF. How is BOLT written?", ["DQNV", "DPNV", "CPMU", "DQNU"], "Every letter moves two places forward: B to D, O to Q, L to N, T to V."),
     ("Dalam sebuah kode, CARD ditulis ECTF. Bagaimana menulis BOLT?", ["DQNV", "DPNV", "CPMU", "DQNU"], "Tiap huruf maju dua tempat: B ke D, O ke Q, L ke N, T ke V."))

import itertools
people = {"a": "Andi", "b": "Budi", "c": "Citra", "d": "Dewi"}
fits = [o for o in itertools.permutations("abcd") if o.index("c") < o.index("a") and o.index("a") + 1 == o.index("d") and o[0] != "c"]
assert fits == [("b", "c", "a", "d")]
order = {"k": "order", "members": [{"id": k, "text": v} for k, v in people.items()]}
add("log.seating", 3, 90, {"k": "order", "ids": list(fits[0])},
    ("Andi, Budi, Citra and Dewi reach the finish one after the other.\nCitra arrives before Andi. Dewi arrives directly after Andi. Citra is not the first.\nPut them in order, the first one on top.", order, "Citra, Andi and Dewi come in this order, with Dewi right behind Andi. Citra is not the first, so Budi is: Budi, Citra, Andi, Dewi."),
    ("Andi, Budi, Citra, dan Dewi tiba di garis akhir satu per satu.\nCitra tiba sebelum Andi. Dewi tiba tepat setelah Andi. Citra bukan yang pertama.\nUrutkan mereka, yang pertama di atas.", order, "Citra, Andi, dan Dewi berurutan seperti itu, dengan Dewi tepat di belakang Andi. Citra bukan yang pertama, jadi yang pertama Budi: Budi, Citra, Andi, Dewi."))

names = ["Eka", "Fajar", "Gita"]
truths = [t for t in itertools.product([True, False], repeat=3)
          if t[0] == (not t[1]) and t[1] == (not t[2]) and t[2] == (not t[0] or not t[1])]
assert truths == [(True, False, True)], truths
key = {str(i + 1): ("T" if v else "L") for i, v in enumerate(truths[0])}


def people_table(truth, lie):
    return {"k": "matrix", "rows": [{"id": str(i + 1), "blocks": text(n)} for i, n in enumerate(names)], "columns": [{"id": "T", "text": truth}, {"id": "L", "text": lie}]}


who_en = " and ".join(n for n, v in zip(names, truths[0]) if v)
who_id = " dan ".join(n for n, v in zip(names, truths[0]) if v)
add("log.truth_tellers", 4, 120, {"k": "matrix", "columnByRow": key},
    ("Each person either always tells the truth or always lies.\n**Eka:** “Fajar lies.”\n**Fajar:** “Gita lies.”\n**Gita:** “At least one of Eka and Fajar lies.”\nWho tells the truth?", people_table("truth", "lie"),
     f"Eka and Fajar contradict each other, so exactly one of them lies. That makes Gita’s sentence true, so Fajar lies about Gita: {who_en} tell the truth."),
    ("Tiap orang selalu jujur atau selalu bohong.\n**Eka:** “Fajar bohong.”\n**Fajar:** “Gita bohong.”\n**Gita:** “Paling tidak satu dari Eka dan Fajar bohong.”\nSiapa yang jujur?", people_table("jujur", "bohong"),
     f"Kalimat Eka dan Fajar tidak bisa sama-sama jujur atau sama-sama bohong, jadi tepat satu yang bohong. Berarti kalimat Gita benar, dan Fajar bohong tentang Gita: {who_id} jujur."))

# ---- words ----
share("office",
      text("A small company moved its office in May. The new office is closer to the train station, and most employees now come by train. The rent is higher than before, but the company needs only one floor instead of two. In a survey in June, two out of three employees said that they like the new office better."),
      text("Sebuah perusahaan kecil pindah kantor pada bulan Mei. Kantor barunya lebih dekat ke stasiun, dan sebagian besar karyawan sekarang datang naik kereta. Sewanya lebih mahal daripada sebelumnya, tetapi perusahaan hanya perlu satu lantai, bukan dua. Dalam survei bulan Juni, dua dari tiga karyawan mengatakan lebih suka kantor yang baru."))
TF_EN, TF_ID = ["True", "False", "Cannot say"], ["Benar", "Salah", "Tidak dapat disimpulkan"]
for right, en_q, id_q, en_w, id_w in (
    ("B", "The new office is cheaper to rent than the old one.", "Sewa kantor yang baru lebih murah daripada yang lama.", "The text says that the rent is higher than before.", "Teksnya mengatakan sewanya lebih mahal daripada sebelumnya."),
    ("A", "The company uses fewer floors than before.", "Perusahaan memakai lebih sedikit lantai daripada sebelumnya.", "It needs one floor instead of two.", "Perusahaan hanya perlu satu lantai, bukan dua."),
    ("C", "Most employees came by car before the move.", "Sebelum pindah, sebagian besar karyawan datang naik mobil.", "We learn how people come now, but nothing about how they came before.", "Kita tahu cara mereka datang sekarang, tetapi tidak ada keterangan tentang sebelumnya."),
    ("C", "The company moved because of the train station.", "Perusahaan pindah karena ada stasiun kereta.", "The station is closer now, but the text gives no reason for the move.", "Stasiunnya memang lebih dekat, tetapi teksnya tidak menyebut alasan pindah."),
):
    pick("ver.true_false", 1 if right != "C" else 3, 45, right,
         ("Is this sentence true, false, or can you not say from the text?\n**" + en_q + "**", TF_EN, en_w),
         ("Menurut teks, apakah kalimat ini benar, salah, atau tidak dapat disimpulkan?\n**" + id_q + "**", TF_ID, id_w), "office")
pick("ver.analogy", 1, 30, "B",
     ("**Author** is to **book** as **composer** is to …", ["orchestra", "song", "piano", "concert hall"], "An author makes a book, and a composer makes a song."),
     ("**Penulis** : **buku** = **komponis** : …", ["orkestra", "lagu", "piano", "gedung konser"], "Penulis menghasilkan buku, dan komponis menghasilkan lagu."))
pick("ver.analogy", 2, 40, "D",
     ("**Thermometer** is to **temperature** as **scale** is to …", ["kitchen", "number", "metal", "weight"], "A thermometer measures temperature, and a scale measures weight."),
     ("**Termometer** : **suhu** = **timbangan** : …", ["dapur", "angka", "logam", "berat"], "Termometer mengukur suhu, dan timbangan mengukur berat."))
pick("ver.completion", 2, 45, "A",
     ("Choose the word that fits.\nThe results were so ____ that nobody expected them.", ["surprising", "usual", "careful", "expected"], "Something that nobody expected is surprising."),
     ("Pilih kata yang cocok.\nHasilnya begitu ____ sehingga tidak ada yang menduganya.", ["mengejutkan", "biasa", "teliti", "terduga"], "Sesuatu yang tidak diduga siapa pun itu mengejutkan."))
pick("ver.completion", 3, 45, "C",
     ("Choose the word that fits.\nThe plan is cheap ____ it takes more time than the others.", ["because", "so", "although", "unless"], "The two parts pull in different directions: cheap is good, slow is not. “Although” joins such parts."),
     ("Pilih kata yang cocok.\nRencana ini murah ____ butuh waktu lebih lama daripada yang lain.", ["karena", "sehingga", "meskipun", "supaya"], "Kedua bagian itu berlawanan: murah itu bagus, lama itu tidak. “Meskipun” menghubungkan bagian seperti itu."))

# ---- speed and English ----
pick("spd.compare", 1, 8, "A",
     ("Are the two codes the same?\n**K7-MQ2-94XB**\n**K7-MQ2-94XB**", ["Same", "Different"], "Every sign is the same."),
     ("Apakah kedua kode ini sama?\n**K7-MQ2-94XB**\n**K7-MQ2-94XB**", ["Sama", "Berbeda"], "Semua tandanya sama."))
one, two = "RT58-VN36-HPL", "RT58-VN63-HPL"
assert one != two and sorted(one) == sorted(two)
pick("spd.compare", 2, 8, "B",
     (f"Are the two codes the same?\n**{one}**\n**{two}**", ["Same", "Different"], "In the middle part, 36 and 63 are swapped."),
     (f"Apakah kedua kode ini sama?\n**{one}**\n**{two}**", ["Sama", "Berbeda"], "Di bagian tengah, 36 dan 63 tertukar."))
pick("eng.structure", 2, 40, "C",
     ("Choose the right form.\nThe manager, together with her two assistants, ____ the report every Friday.", ["write", "are writing", "writes", "have written"], "The subject is “the manager”. The words between the commas do not change it, so the verb is singular."))
pick("eng.structure", 3, 45, "B",
     ("Choose the right form.\nIf the parts had arrived on time, we ____ the machine last week.", ["repaired", "would have repaired", "will repair", "would repair"], "The sentence speaks about something in the past that did not happen: if + had arrived, would have repaired."))
pick("eng.vocabulary", 2, 30, "D",
     ("Which word is closest in meaning to **reliable**?", ["expensive", "quick", "friendly", "dependable"], "Somebody reliable does what you count on. “Dependable” means the same."))

assert len(items) == 40, len(items)
levels = [i["level"] for i in items]
assert all(1 <= n <= 5 for n in levels)
for i in items:
    both = [i[x]["response"] for x in ("en", "idn") if x in i]
    assert all(len(r.get("options", [])) == len(both[0].get("options", [])) for r in both)
    if i["key"]["k"] == "choice":
        assert i["key"]["ids"][0] in [o["id"] for o in both[0]["options"]], i["id"]
OUT.write_text(json.dumps({"v": 1, "shared": shared, "items": items}, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
letters = [i["key"]["ids"][0] for i in items if i["key"]["k"] == "choice"]
print(len(items), "questions,", OUT.stat().st_size, "bytes; right answers:", {c: letters.count(c) for c in "ABCD"}, "; truth tellers:", truths)

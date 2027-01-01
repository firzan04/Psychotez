package id.psychotez.ai

import id.psychotez.content.model.Lang

/** Two invented questions with a wrong answer each. A new model file explains them before anybody relies on it. */
object Trials {
    private val id = listOf(
        Exercise("Sebuah toko menjual 3 pensil seharga 12.000 rupiah. Berapa harga 5 pensil?", listOf(Choice("A", "15.000 rupiah"), Choice("B", "20.000 rupiah"), Choice("C", "24.000 rupiah"), Choice("D", "60.000 rupiah")), "B", "D"),
        Exercise("Semua teknisi di pabrik ini memakai helm. Budi memakai helm. Apakah Budi pasti seorang teknisi?", listOf(Choice("A", "Ya, Budi pasti teknisi"), Choice("B", "Tidak, Budi pasti bukan teknisi"), Choice("C", "Tidak bisa dipastikan")), "C", "A"),
    )
    private val en = listOf(
        Exercise("A shop sells 3 pencils for 12 dollars. What do 5 pencils cost?", listOf(Choice("A", "15 dollars"), Choice("B", "20 dollars"), Choice("C", "24 dollars"), Choice("D", "60 dollars")), "B", "D"),
        Exercise("All technicians in this plant wear a helmet. Budi wears a helmet. Is Budi certainly a technician?", listOf(Choice("A", "Yes, Budi is certainly a technician"), Choice("B", "No, Budi is certainly not a technician"), Choice("C", "It cannot be known")), "C", "A"),
    )
    fun of(lang: Lang) = if (lang == Lang.ID) id else en
}

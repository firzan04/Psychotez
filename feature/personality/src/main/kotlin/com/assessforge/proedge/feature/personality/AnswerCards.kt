package com.assessforge.proedge.feature.personality

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.question.Letter
import com.assessforge.proedge.ui.question.Mark
import com.assessforge.proedge.ui.question.Pick
import com.assessforge.proedge.ui.tr
import id.psychotez.content.model.Block
import id.psychotez.personality.Sheet
import id.psychotez.personality.pairCell
import id.psychotez.personality.rankCell
import id.psychotez.personality.tickCell
import id.psychotez.personality.ticks

internal fun List<Block>.text(): String = filterIsInstance<Block.Text>().joinToString("\n") { b -> b.runs.joinToString("") { it.t } }
private fun mark(chosen: Boolean) = Mark.of(chosen, null)

/** Each card can be the one or the other. Choosing one takes the other away. */
@Composable
internal fun PairCards(options: List<InstrumentItem.Option>, cell: String, first: Int, second: Int, onCell: (String) -> Unit) {
    for (o in options) { val letter = o.id[0]; val mine = letter in cell; InfoCard(border = if (mine) App.colors.accent else App.colors.outline.copy(alpha = 0.45f)) {
        BlockView(o.blocks)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) { listOf(first, second).forEachIndexed { place, name ->
            val on = cell[place] == letter
            Row(Modifier.selectable(on, role = Role.RadioButton) { onCell(pairCell(cell, place, letter)) }.defaultMinSize(minWidth = 120.dp, minHeight = 48.dp).padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(on, null); Words(tr(name), weight = if (on) FontWeight.Bold else null)
            }
        } }
    } }
}

@Composable
internal fun OneOf(options: List<Pair<String, Int>>, cell: String, onCell: (String) -> Unit) { for ((id, name) in options) Pick(cell == id, mark(cell == id), several = false, open = true, modifier = Modifier.fillMaxWidth(), onClick = { onCell(id) }) { Words(tr(name), Modifier.weight(1f)) } }

@Composable
internal fun OptionCards(options: List<InstrumentItem.Option>, cell: String, letters: Boolean, onCell: (String) -> Unit) {
    for (o in options) Pick(cell == o.id, mark(cell == o.id), several = false, open = true, modifier = Modifier.fillMaxWidth(), onClick = { onCell(o.id) }) { if (letters) Letter(o.id, mark(cell == o.id)); BlockView(o.blocks, Modifier.weight(1f)) }
}

/** Taps give the ranks 1 to 4 in order. */
@Composable
internal fun RankCards(options: List<InstrumentItem.Option>, cell: String, onCell: (String) -> Unit) {
    Muted(tr(R.string.per_rank_hint))
    options.forEachIndexed { n, o -> val rank = cell[n].takeIf { it != Sheet.NONE }; val said = (if (rank == null) tr(R.string.per_rank_none) else tr(R.string.per_rank, rank.digitToInt())).toString()
        Pick(rank != null, mark(rank != null), several = true, open = true, modifier = Modifier.fillMaxWidth().semantics { stateDescription = said }, onClick = { onCell(rankCell(cell, n)) }) { Letter(rank?.toString() ?: "", mark(rank != null)); BlockView(o.blocks, Modifier.weight(1f)) }
    }
}

@Composable
internal fun TickCards(options: List<InstrumentItem.Option>, cell: String, onCell: (String) -> Unit) {
    Muted(tr(R.string.per_tick_hint)); val on = ticks(cell)
    options.forEachIndexed { n, o -> Pick(n in on, mark(n in on), several = true, open = true, modifier = Modifier.fillMaxWidth(), onClick = { onCell(tickCell(if (n in on) on - n else on + n)) }) { Checkbox(n in on, null); BlockView(o.blocks, Modifier.weight(1f)) } }
}

package app.moneta.core.designsystem.ios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.SKELETON_LABEL
import app.moneta.core.designsystem.component.SkeletonBar
import app.moneta.core.designsystem.component.SkeletonEnvelopeRow
import app.moneta.core.designsystem.component.SkeletonHeading
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.component.SkeletonPaintProvider
import app.moneta.core.designsystem.component.SkeletonReport
import app.moneta.core.designsystem.component.SkeletonRow
import app.moneta.core.designsystem.component.SkeletonShare
import app.moneta.core.designsystem.component.SkeletonShares
import app.moneta.core.designsystem.component.rememberReducedMotion
import app.moneta.core.designsystem.component.rememberSkeletonShown

private class SkeletonItem(override val key: String, override val height: Float, val content: @Composable () -> Unit) : LinkedItem

/** [app.moneta.core.designsystem.component.MtSkeleton] in the cards of iPhone, a list of [link] to stand under the bar. */
@Composable
fun IosSkeleton(link: ScrollLink, kind: SkeletonKind) {
    if (!rememberSkeletonShown()) return
    SkeletonPaintProvider(rememberReducedMotion()) {
        val items = remember(kind) { skeletonItems(kind) }
        Box(Modifier.clearAndSetSemantics { contentDescription = SKELETON_LABEL }) {
            LinkedList(link, items) { items(items, key = { it.key }) { it.content() } }
        }
    }
}

private fun skeletonItems(kind: SkeletonKind): List<SkeletonItem> = buildList {
    fun item(height: Float, content: @Composable () -> Unit) = add(SkeletonItem("skeleton$size", height, content))
    fun gap(height: Int) = item(height.toFloat()) { Box(Modifier.height(height.dp)) }
    fun card(height: Float, content: @Composable () -> Unit) = item(height) {
        GroupCell(RowPlace(first = true, last = true)) { Column(Modifier.fillMaxWidth().padding(16.dp)) { content() } }
    }
    fun group(rows: Int, separator: (Int) -> Dp, content: @Composable (Int) -> Unit) = repeat(rows) { row ->
        item(RowHeight.value) {
            GroupCell(RowPlace(first = row == 0, last = row == rows - 1), separatorInset = separator(row)) { content(row) }
        }
    }
    when (kind) {
        SkeletonKind.Rows, SkeletonKind.Table -> {
            var number = 0
            listOf(3, 2, 3, 1).forEach { rows ->
                item(38f) { SkeletonHeading(140, 14, 60, 10, 32.dp) }
                val before = number
                group(rows, { TextStart }) {
                    val row = before + it + 1
                    SkeletonRow(IosMetrics.Avatar, 90 + row * 37 % 80, 120 + row * 53 % 90, 72, RowHeight)
                }
                number += rows
            }
        }
        SkeletonKind.Cards -> {
            card(120f) {
                SkeletonBar(110, 12)
                SkeletonBar(170, 26, top = 10)
                SkeletonShare(0.86f, 10, top = 12)
                SkeletonShare(0.62f, 10, top = 8)
            }
            listOf(3, 2).forEachIndexed { group, rows ->
                item(48f) { SkeletonHeading(if (group == 0) 110 else 150, 14, 64, 12, 32.dp, Modifier.padding(top = 10.dp)) }
                group(rows, { TextStart }) {
                    SkeletonRow(IosMetrics.Avatar, 90 + (it + group) * 37 % 70, 80 + (it + group) * 53 % 50, 84, RowHeight)
                }
            }
        }
        SkeletonKind.Envelopes -> {
            card(126f) {
                SkeletonBar(150, 12)
                SkeletonBar(170, 26, top = 10)
                SkeletonBar(Modifier.padding(top = 12.dp).size(130.dp, 34.dp), RoundedCornerShape(20.dp))
            }
            item(66f) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 20.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    listOf(84, 72, 72).forEach {
                        Column {
                            SkeletonBar(it * 4 / 5, 10)
                            SkeletonBar(it, 14, top = 8)
                        }
                    }
                }
            }
            listOf(3, 4, 2).forEachIndexed { group, rows ->
                if (group > 0) gap(12)
                group(rows, { if (it == 0) TextStart else ChildTextStart }) {
                    SkeletonEnvelopeRow(80 + (it + group) * 37 % 60, 130 + (it + group) * 29 % 40, RowHeight, if (it == 0) 16.dp else 32.dp)
                }
            }
        }
        SkeletonKind.Charts -> {
            card(90f) { SkeletonReport(6) }
            gap(12)
            card(196f) { SkeletonReport(8) { SkeletonShares() } }
            gap(12)
            card(246f) { SkeletonReport(150) }
        }
    }
}

private val RowHeight = 52.dp
private val TextStart = 60.dp
private val ChildTextStart = 76.dp

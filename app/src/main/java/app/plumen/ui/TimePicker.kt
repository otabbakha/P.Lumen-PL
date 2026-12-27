package app.plumen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.plumen.R
import kotlinx.coroutines.launch

private val ItemH = 44.dp
private val WheelH = 180.dp

/**
 * The app's own time picker (used everywhere a time is needed): two wheels, hour and minute in
 * 5-minute steps. With [days] it also shows the repeat days, quick choices and a summary sentence.
 */
@Composable
fun TimeWheelDialog(
    title: String,
    hour: Int,
    minute: Int,
    days: List<Boolean>? = null,
    onDismiss: () -> Unit,
    onSave: (hour: Int, minute: Int, days: List<Boolean>?) -> Unit,
) {
    val p = P.c
    var h by remember { mutableIntStateOf(hour.coerceIn(0, 23)) }
    var m by remember { mutableIntStateOf(((minute.coerceIn(0, 59) + 2) / 5 * 5).coerceAtMost(55)) }
    var sel by remember { mutableStateOf(days) }
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(p.card).border(1.dp, p.border.copy(alpha = 0.6f), shape).padding(18.dp),
        ) {
            Txt(title, size = 20, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))
            WheelBox {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Wheel((0..23).toList(), h) { h = it }
                    Txt(":", size = 30, weight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 6.dp))
                    Wheel((0..55 step 5).toList(), m) { m = it }
                }
            }
            val d = sel
            if (d != null) {
                Spacer(Modifier.height(16.dp))
                Txt(stringResource(R.string.repeat), size = 13, color = p.muted)
                Spacer(Modifier.height(8.dp))
                val names = remember { java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT, app.plumen.core.wordLocale()).take(2) } }
                ChipFlow {
                    names.forEachIndexed { i, n -> Chip(n, d[i]) { sel = d.mapIndexed { k, v -> if (k == i) !v else v } } }
                }
                val presets = listOf(
                    stringResource(R.string.preset_weekdays) to List(7) { it < 5 },
                    stringResource(R.string.preset_weekend) to List(7) { it >= 5 },
                    stringResource(R.string.preset_daily) to List(7) { true },
                )
                ChipFlow { presets.forEach { (label, v) -> Chip(label, d == v) { sel = v } } }
                Spacer(Modifier.height(6.dp))
                Txt(repeatSummary("%02d:%02d".format(h, m), d, names), size = 13, color = p.muted)
            }
            Spacer(Modifier.height(18.dp))
            PButton(stringResource(R.string.save), Modifier.fillMaxWidth(), selected = true, enabled = d == null || d.any { it }) { onSave(h, m, d) }
            Spacer(Modifier.height(8.dp))
            PButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), onClick = onDismiss)
        }
    }
}

/** "Your car starts the climate at 06:45 on weekdays." */
@Composable
fun repeatSummary(time: String, days: List<Boolean>, names: List<String>): String {
    val n = days.count { it }
    if (n == 0) return stringResource(R.string.no_day_chosen)
    val when_ = when (days) {
        List(7) { true } -> stringResource(R.string.sum_daily)
        List(7) { it < 5 } -> stringResource(R.string.sum_weekdays)
        List(7) { it >= 5 } -> stringResource(R.string.sum_weekend)
        else -> stringResource(R.string.sum_days, names.filterIndexed { i, _ -> days[i] }.joinToString(", "))
    }
    return stringResource(R.string.program_summary, time, when_)
}

/** The frame of the wheels: a band behind the chosen row, and a soft fade at the top and bottom. */
@Composable
private fun WheelBox(content: @Composable () -> Unit) {
    val p = P.c
    Box(
        Modifier.fillMaxWidth().height(WheelH).clip(RoundedCornerShape(18.dp)).background(p.surface),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(ItemH).clip(RoundedCornerShape(12.dp)).background(p.card))
        content()
        Box(Modifier.fillMaxWidth().height(WheelH).background(Brush.verticalGradient(
            0f to p.surface, 0.28f to Color.Transparent, 0.72f to Color.Transparent, 1f to p.surface,
        )))
    }
}

/** At its first or last value the wheel stops: the sheet it lies in must not move along. */
private object KeepScroll : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
}

/** One wheel for a list of values, shown as [text]. [onShown] follows it while it turns; [onChange] comes once it stands still. */
@Composable
fun ValueWheel(values: List<Int>, value: Int, text: @Composable (Int) -> String, onShown: (Int) -> Unit = {}, onChange: (Int) -> Unit) = WheelBox {
    Wheel(values, value, Modifier.fillMaxWidth().nestedScroll(KeepScroll), text, sizes = 24 to 18, onStill = onChange, onChange = onShown)
}

@Composable
private fun Wheel(
    values: List<Int>, value: Int, width: Modifier = Modifier.width(76.dp), text: @Composable (Int) -> String = { "%02d".format(it) },
    sizes: Pair<Int, Int> = 30 to 22, onStill: ((Int) -> Unit)? = null, onChange: (Int) -> Unit,
) {
    val p = P.c
    val start = values.indexOf(value).coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val fling = rememberSnapFlingBehavior(state)
    val scope = rememberCoroutineScope()
    val itemPx = with(LocalDensity.current) { ItemH.toPx() }
    val center by remember {
        derivedStateOf {
            (state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > itemPx / 2) 1 else 0).coerceIn(0, values.lastIndex)
        }
    }
    LaunchedEffect(center) { onChange(values[center]) }
    if (onStill != null) {
        val still by rememberUpdatedState(onStill)
        val known by rememberUpdatedState(value)
        LaunchedEffect(state) {
            snapshotFlow { state.isScrollInProgress }.collect { moving -> if (!moving && values[center] != known) still(values[center]) }
        }
        // Closed while it still turns: what is in the middle counts.
        androidx.compose.runtime.DisposableEffect(state) { onDispose { if (values[center] != known) still(values[center]) } }
    }
    val none = remember { MutableInteractionSource() }
    LazyColumn(
        width.height(WheelH),
        state = state, flingBehavior = fling,
        contentPadding = PaddingValues(vertical = (WheelH - ItemH) / 2),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(values) { i, v ->
            val on = i == center
            Box(
                Modifier.height(ItemH).fillMaxWidth().clickable(none, null) { scope.launch { state.animateScrollToItem(i) } },
                contentAlignment = Alignment.Center,
            ) {
                Txt(text(v), size = if (on) sizes.first else sizes.second, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) p.text else p.dim)
            }
        }
    }
}

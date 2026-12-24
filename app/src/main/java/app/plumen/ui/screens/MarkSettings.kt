package app.plumen.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.ui.CarPaint
import app.plumen.ui.Card
import app.plumen.ui.Chip
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.Segmented
import app.plumen.ui.Txt
import app.plumen.ui.carMark

/** "Car · Blue, Black": what marks the car on the map, in short. */
@Composable
internal fun markText(s: app.plumen.data.AppSettings): String {
    if (s.mapArrow) return stringResource(R.string.map_mark_arrow)
    val paints = listOf(s.carBody, s.carRoof).map { stringResource(CarPaint.of(it)?.label ?: R.string.car_from_picture) }.distinct()
    return stringResource(R.string.map_mark_car) + " · " + paints.joinToString(", ")
}

/** Settings › Navigation and map: what marks the car on the map, and in which colours. */
@Composable
internal fun MarkSettings(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    Card(padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(if (s.mapArrow) R.string.map_mark_arrow_note else R.string.map_mark_sub), size = 13, color = p.muted, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Image(carMark(vm, 45.0).second.asImageBitmap(), null, Modifier.size(63.dp))
        }
        Spacer(Modifier.height(10.dp))
        Segmented(listOf(false to stringResource(R.string.map_mark_car), true to stringResource(R.string.map_mark_arrow)), s.mapArrow) { v -> vm.update { it.copy(mapArrow = v) } }
        if (!s.mapArrow) {
            Paints(stringResource(R.string.car_body), CarPaint.of(s.carBody)) { c -> vm.update { it.copy(carBody = c?.name.orEmpty()) } }
            Paints(stringResource(R.string.car_roof), CarPaint.of(s.carRoof)) { c -> vm.update { it.copy(carRoof = c?.name.orEmpty()) } }
            Txt(stringResource(R.string.car_paint_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

/** As on the picture (null), or one of the colours. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Paints(title: String, chosen: CarPaint?, onPick: (CarPaint?) -> Unit) {
    val p = P.c
    Txt(title, size = 15, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    Chip(stringResource(R.string.car_from_picture), chosen == null) { onPick(null) }
    Spacer(Modifier.height(6.dp))
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        CarPaint.entries.forEach { c ->
            val name = stringResource(c.label)
            Box(Modifier.size(40.dp).clip(CircleShape).selectable(c == chosen, role = Role.RadioButton) { onPick(c) }.semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp).border(2.dp, if (c == chosen) p.active else p.border, CircleShape).padding(4.dp).background(Color(c.argb), CircleShape))
            }
        }
    }
}

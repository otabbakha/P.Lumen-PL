package app.plumen.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plumen.R
import app.plumen.data.Units
import app.plumen.db.Trip
import app.plumen.db.TripCategory
import app.plumen.domain.DayPlan
import app.plumen.domain.MyPlace
import app.plumen.domain.MyPlaces
import app.plumen.domain.Stats
import app.plumen.domain.TripGroup
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.Places
import app.plumen.ui.Txt
import app.plumen.ui.largeFont

/**
 * Names for [points]: saved places by their own name, the others looked up one after another (null until then).
 * The one at [about] is not sure: only its town, with "≈".
 */
@Composable
internal fun rememberNames(points: List<DayPlan.Point?>, places: List<MyPlace>, about: Int? = null): List<String?> {
    val ctx = LocalContext.current
    val saved = points.map { pt -> pt?.let { MyPlaces.near(places, it.lat, it.lon) }?.let { placeName(it) } }
    val open = points.filterIndexed { i, pt -> pt != null && saved[i] == null }.filterNotNull().distinct()
    val start = remember(open) { open.mapNotNull { pt -> Places.known(pt.lat, pt.lon)?.let { pt to it } }.toMap() }
    val found by produceState(start, open) {
        value = start
        open.filter { it !in start }.forEach { pt -> Places.name(ctx, pt.lat, pt.lon)?.let { value = value + (pt to it) } }
    }
    val short = DayPlan.shortNames(points.mapIndexed { i, pt -> if (saved[i] == null && i != about) found[pt] else null })
    return points.indices.map { saved[it] ?: if (it == about) found[points[it]]?.let(DayPlan::aboutTown) else short[it] }
}

/** Below a place that is not sure. */
@Composable
internal fun DrivenOnNote(modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.Top) {
    Icon(Ic.info, null, tint = P.c.muted, modifier = Modifier.padding(top = 2.dp).size(14.dp))
    Spacer(Modifier.width(8.dp))
    Txt(stringResource(R.string.may_have_driven_on), size = 12, color = P.c.muted)
}

/**
 * One shown trip: when it started, start above destination so that no place is cut, and the
 * kilometres large on the right. Trips shown as one are a chain with a number for every stop,
 * the time there and what each part took. [unsure]: the car may have driven on from the destination.
 */
@Composable
internal fun TripLine(g: TripGroup, places: List<MyPlace>, history: List<Trip>, unsure: Boolean, modifier: Modifier = Modifier) {
    val p = P.c
    val stations = remember(g) { DayPlan.stations(g) }
    val written = remember(g) { DayPlan.addresses(g) }
    val names = rememberNames(stations, places, about = stations.lastIndex.takeIf { unsure }).mapIndexed { i, n -> n ?: written[i].takeIf { stations[i] == null } }
    val chain = g.count > 1
    if (!chain && tmpLidl == null) tmpLidl = g.startTs
    if (tmpLidl == g.startTs) return TripLineNamed(g, history, modifier, listOf("Mannheim, Paradeplatz", if (java.util.Locale.getDefault().language == "de") "Mannheim, bei Lidl" else "Mannheim, near Lidl"))
    // On a very short trip the consumption says nothing.
    val cons = if (g.distanceKm < 2) null
        else g.kwhPer100?.let { Fmt.approx(g.kwhEstimated, Fmt.useUnit(it)) } ?: g.lPer100?.let { Fmt.n(it, 1) + " " + Fmt.fuelUse }
    val vs = remember(g, history) { Stats.vsUsual(g, history) }?.takeIf { !it.usual }
    val side = if (largeFont) TextAlign.Start else TextAlign.End
    val way: @Composable () -> Unit = {
        names.forEachIndexed { i, name ->
            val last = i == names.lastIndex
            Station(
                time = if (i == 0) Fmt.time(g.startTs) else if (chain) Fmt.time(g.trips[i - 1].endTs) else "",
                name = name ?: when {
                    i > 0 && stations[i] == null -> stringResource(R.string.place_unknown)
                    i == 0 -> stringResource(R.string.start)
                    last -> stringResource(R.string.destination)
                    else -> "–"
                },
                number = (i + 1).takeIf { chain }, first = i == 0, last = last,
                leg = if (chain && !last) legText(g.trips[i]) else null,
                fastSec = g.fastSec.getOrNull(i - 1),
                line = if (chain && i == names.lastIndex - 1) p.active else p.muted.copy(alpha = 0.35f),
            )
        }
    }
    val totals: @Composable () -> Unit = {
        Row {
            Txt(Fmt.dist(g.distanceKm, 1), size = 19, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
            Txt(" " + Units.distance.short, size = 12, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        if (cons != null) {
            val color = if (vs?.less == true) p.green else p.red
            Text(
                buildAnnotatedString {
                    append(cons)
                    if (vs != null) withStyle(SpanStyle(color)) { append(" ·\u00a0" + Fmt.signedPct(if (g.kwhPer100 != null) Units.usePct(vs.pct) else vs.pct).replace(' ', '\u00a0')) }
                },
                color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, textAlign = side,
            )
        }
        if (chain) Txt(stopsText(g.count - 1), size = 12, color = p.muted, maxLines = 2, align = side)
        if (g.category != TripCategory.PRIVATE) Txt(categoryLabel(g.category), size = 12, color = p.muted, maxLines = 1)
    }
    // With a large font the totals go above the way, so the places have the whole width.
    if (largeFont) Column(modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 2.dp)) {
        totals()
        Spacer(Modifier.height(8.dp))
        way()
    } else Row(modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 2.dp)) {
        Column(Modifier.weight(1f)) { way() }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.widthIn(max = 136.dp), horizontalAlignment = Alignment.End) { totals() }
    }
}

/** "4.2 km · 0.7 kWh"; only the kilometres while the energy is not known. */
private fun legText(t: Trip): String =
    listOfNotNull(Fmt.km(t.distanceKm, 1), t.kwh?.let { Fmt.approx(t.kwhEstimated, Fmt.kwh(it)) } ?: t.fuelL?.let { Fmt.litres(it) }).joinToString(" · ")

/** A place on the way: time, dot or number, name; below it the line on to the next one, as long as the name needs. */
@Composable
private fun Station(time: String, name: String, number: Int?, first: Boolean, last: Boolean, leg: String?, fastSec: Long?, line: Color) {
    val p = P.c
    // In text units, so everything still lines up with a large system font.
    val (row, mark, clock) = with(LocalDensity.current) { Triple(20.sp.toDp(), 16.sp.toDp(), 13.sp.toDp() * (if (Fmt.time(0).length > 5) 5.1f else 3.1f)) }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Text(time, color = if (first) p.muted else p.dim, fontSize = 13.sp, lineHeight = 20.sp, maxLines = 1, modifier = Modifier.width(clock))
        Column(Modifier.width(mark).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(row), contentAlignment = Alignment.Center) {
                val dot = Modifier.size(if (number != null) mark else 7.dp)
                Box(if (last) dot.background(p.active, CircleShape) else dot.border(1.5.dp, p.muted, CircleShape), contentAlignment = Alignment.Center) {
                    if (number != null) Text(
                        number.toString(), color = if (last) p.card else p.muted, fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (!last) Box(Modifier.weight(1f).padding(vertical = if (number != null) 2.dp else 0.dp).width(1.5.dp).background(line, CircleShape))
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = if (first) p.muted else p.text, fontSize = 14.sp, lineHeight = 20.sp)
            if (fastSec != null) Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.bolt, null, tint = p.green, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(4.dp))
                val label = stringResource(R.string.trip_fast_charging); val time = Fmt.duration(fastSec).replace(' ', '\u00a0')
                // On a narrow screen with a large font the word still breaks at a syllable.
                Text(
                    "$label · $time", color = p.green, fontSize = 12.sp, lineHeight = 17.sp,
                    style = if (largeFont) LocalTextStyle.current.copy(hyphens = Hyphens.Auto) else LocalTextStyle.current,
                )
            }
            if (leg != null) Text(leg, color = p.dim, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(vertical = 3.dp))
            else if (!last) Spacer(Modifier.height(6.dp))
        }
    }
}

private var tmpLidl: Long? = null

@Composable
private fun TripLineNamed(g: TripGroup, history: List<Trip>, modifier: Modifier, names: List<String?>) {
    val unsure = false
    val p = P.c
    val stations = remember(g) { DayPlan.stations(g) }
    val chain = g.count > 1
    // On a very short trip the consumption says nothing.
    val cons = if (g.distanceKm < 2) null
        else g.kwhPer100?.let { Fmt.approx(g.kwhEstimated, Fmt.useUnit(it)) } ?: g.lPer100?.let { Fmt.n(it, 1) + " " + Fmt.fuelUse }
    val vs = remember(g, history) { Stats.vsUsual(g, history) }?.takeIf { !it.usual }
    val side = if (largeFont) TextAlign.Start else TextAlign.End
    val way: @Composable () -> Unit = {
        names.forEachIndexed { i, name ->
            val last = i == names.lastIndex
            Station(
                time = if (i == 0) Fmt.time(g.startTs) else if (chain) Fmt.time(g.trips[i - 1].endTs) else "",
                name = name ?: when {
                    i > 0 && stations[i] == null -> stringResource(R.string.place_unknown)
                    i == 0 -> stringResource(R.string.start)
                    last -> stringResource(R.string.destination)
                    else -> "–"
                },
                number = (i + 1).takeIf { chain }, first = i == 0, last = last,
                leg = if (chain && !last) legText(g.trips[i]) else null,
                fastSec = g.fastSec.getOrNull(i - 1),
                line = if (chain && i == names.lastIndex - 1) p.active else p.muted.copy(alpha = 0.35f),
            )
        }
    }
    val totals: @Composable () -> Unit = {
        Row {
            Txt(Fmt.dist(g.distanceKm, 1), size = 19, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
            Txt(" " + Units.distance.short, size = 12, color = p.muted, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        if (cons != null) {
            val color = if (vs?.less == true) p.green else p.red
            Text(
                buildAnnotatedString {
                    append(cons)
                    if (vs != null) withStyle(SpanStyle(color)) { append(" ·\u00a0" + Fmt.signedPct(if (g.kwhPer100 != null) Units.usePct(vs.pct) else vs.pct).replace(' ', '\u00a0')) }
                },
                color = p.muted, fontSize = 12.sp, lineHeight = 17.sp, textAlign = side,
            )
        }
        if (chain) Txt(stopsText(g.count - 1), size = 12, color = p.muted, maxLines = 2, align = side)
        if (g.category != TripCategory.PRIVATE) Txt(categoryLabel(g.category), size = 12, color = p.muted, maxLines = 1)
    }
    // With a large font the totals go above the way, so the places have the whole width.
    if (largeFont) Column(modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 2.dp)) {
        totals()
        Spacer(Modifier.height(8.dp))
        way()
    } else Row(modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 2.dp)) {
        Column(Modifier.weight(1f)) { way() }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.widthIn(max = 136.dp), horizontalAlignment = Alignment.End) { totals() }
    }
}

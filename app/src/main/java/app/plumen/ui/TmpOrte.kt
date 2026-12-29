package app.plumen.ui
import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.plumen.R
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import app.plumen.tmpPage
import app.plumen.ui.screens.spot
import app.plumen.ui.screens.BOLT
import kotlinx.serialization.json.*
import org.maplibre.android.maps.Style

private fun prop(n: String) = Runtime.getRuntime().exec(arrayOf("getprop", n)).inputStream.bufferedReader().readText().trim()
private val kind by lazy { prop("debug.kind") }
private fun data(ctx: Context) = Json.parseToJsonElement(ctx.assets.open("tmp_orte.json").bufferedReader().readText()).jsonObject
private lateinit var tmpApp: Context
private fun color(d: JsonObject, icon: String, dark: Boolean): String {
    val t = if (dark) "dark" else "light"
    return if (kind != "a") d.getValue("b").jsonObject.getValue(d.getValue("groups").jsonObject.getValue(icon).jsonPrimitive.content).jsonObject.getValue(t).jsonPrimitive.content else d.getValue("a").jsonObject.getValue(t).jsonPrimitive.content
}
internal fun tmpOrte(style: String, dark: Boolean): String {
    if (tmpPage != "city" || kind == "0") return style
    val d = data(tmpApp)
    val icons = d.getValue("icons").jsonObject.keys.toList()
    fun ink(l: JsonObject) = run {
        // The name has the colour of its symbol.
        val image = l.getValue("layout").jsonObject.getValue("icon-image")
        buildJsonArray { add("match"); add(image); icons.forEach { i -> add("poi_" + i); add(color(d, i, dark)) }; add(d.getValue("a").jsonObject.getValue(if (dark) "dark" else "light").jsonPrimitive.content) }
    }
    val halo = if (dark) "#121418" else "#FBFBFA"
    val more = d.getValue("layers").jsonArray.map { l -> Json.parseToJsonElement(l.toString().let { if (prop("debug.drive") == "deep") it.replace(Regex("\"text-field\":.*?,\"text-font\""), "\"text-field\":\"\",\"text-font\"") else it }.replace("\"@@\"", ink(l.jsonObject).toString()).replace("@halo", halo)) }
    val all = Json.parseToJsonElement(style).jsonObject
    return JsonObject(all + ("layers" to JsonArray(all.getValue("layers").jsonArray.flatMap { l -> (if (l.jsonObject.getValue("id").jsonPrimitive.content == "lines_dotted") more else emptyList()) + l }))).toString()
}
internal fun tmpPics(ctx: Context, s: Style, dark: Boolean) {
    if (tmpPage != "city" || kind == "0") return
    val d = data(ctx)
    d.getValue("icons").jsonObject.forEach { (name, path) ->
        val small = name == "stop" || name == "park"
        s.addImage("poi_" + name, tmpCircle(ctx, path.jsonPrimitive.content, color(d, name, dark), dark, if (small) 14f else 18f))
    }
}
private fun tmpCircle(ctx: Context, path: String, fill: String, dark: Boolean, dp: Float) = mapBitmap(ctx, dp + 3f, dp + 3f) { c ->
    val m = c.width / 2f; val px = c.width / (dp + 3f)
    val q = Paint(Paint.ANTI_ALIAS_FLAG)
    q.color = mapGround(dark); c.drawCircle(m, m, m, q)
    q.color = android.graphics.Color.parseColor(fill); c.drawCircle(m, m, dp / 2 * px, q)
    val sc = dp * 0.72f * px / 24f; c.translate(m - 12 * sc, m - 12 * sc); c.scale(sc, sc)
    q.style = Paint.Style.STROKE; q.strokeWidth = 2.4f; q.strokeCap = Paint.Cap.ROUND; q.strokeJoin = Paint.Join.ROUND; q.color = android.graphics.Color.WHITE
    c.drawPath(androidx.core.graphics.PathParser.createPathFromPathData(path), q)
}
private class TmpPlace(val name: String, val type: String, val icon: String, val at: MapPoint, val address: String?, val today: String?, val week: List<Pair<String, String>>, val phone: String?, val web: String?)
private val PLACES = mapOf(
    "full" to TmpPlace("REWE", "Supermarkt", "market", MapPoint(53.55127, 9.99681), "Ballindamm 40", "07:00–22:00", listOf("Mo–Do" to "07:00–22:00", "Fr–Sa" to "07:00–23:00", "So" to "geschlossen"), "+49 40 27169854", "rewe.de"),
    "addr" to TmpPlace("Alsterpavillon", "Restaurant", "food", MapPoint(53.5541, 9.99202), "Jungfernstieg 54", null, emptyList(), null, null),
    "noaddr" to TmpPlace("Thalia Apotheke", "Apotheke", "pharmacy", MapPoint(53.55063, 9.99983), null, "08:00–20:00", listOf("Mo–Fr" to "08:00–20:00", "Sa" to "10:00–20:00", "So" to "geschlossen"), null, null),
)
private val PHONE = androidx.compose.ui.graphics.vector.ImageVector.Builder(defaultWidth = androidx.compose.ui.unit.Dp(24f), defaultHeight = androidx.compose.ui.unit.Dp(24f), viewportWidth = 24f, viewportHeight = 24f).addPath(
    androidx.compose.ui.graphics.vector.PathParser().parsePathString("M6 3h3l1.6 5-2.1 1.6a12 12 0 0 0 5.9 5.9l1.6-2.1 5 1.6v3a2 2 0 0 1-2 2A16 16 0 0 1 4 5a2 2 0 0 1 2-2z").toNodes(),
    stroke = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.White), strokeLineWidth = 2f, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round).build()

@Composable private fun TmpSheet(pl: TmpPlace, open: Boolean) = TallSheet({}, fit = true) { _ ->
    val p = P.c; val ctx = LocalContext.current; val d = remember { data(ctx) }
    GlassColumn(rememberScrollState(), title = {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(remember { tmpCircle(ctx, d.getValue("icons").jsonObject.getValue(pl.icon).jsonPrimitive.content, color(d, pl.icon, p.dark), p.dark, 40f).asImageBitmap() }, null, Modifier.size(43.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Txt(pl.name, size = 20, weight = FontWeight.SemiBold); Txt(pl.type, size = 13, color = p.muted) }
        }
    }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            Spacer(Modifier.height(4.dp))
            SheetCard {
                pl.address?.let { a -> row { ListRow(Ic.pin, a, chevron = false) } }
                pl.today?.let { t -> row { Column {
                    Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.clock, null, tint = p.muted, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(14.dp))
                        Txt("Heute $t", size = 15, modifier = Modifier.weight(1f))
                        Icon(Ic.chevron, null, tint = p.dim, modifier = Modifier.size(18.dp).rotate(if (open) 270f else 90f))
                    }
                    if (open) Column(Modifier.padding(start = 34.dp, bottom = 12.dp)) { pl.week.forEach { (day, h) -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) { Txt(day, size = 14, color = p.muted, modifier = Modifier.weight(0.4f)); Txt(h, size = 14, modifier = Modifier.weight(0.6f)) } } }
                } } }
                pl.phone?.let { n -> row { ListRow(PHONE, n) { } } }
                pl.web?.let { w -> row { ListRow(Ic.globe, w) { } } }
            }
            if (pl.address != null || pl.today != null) Txt("Aus OpenStreetMap, kann veraltet sein.", size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
            Spacer(Modifier.height(16.dp))
            if (largeFont) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton(stringResource(R.string.map_route_here), Modifier.fillMaxWidth(), icon = Ic.flag, selected = true) { }
                PButton(stringResource(R.string.map_save_place), Modifier.fillMaxWidth(), icon = Ic.bookmark) { }
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton(stringResource(R.string.map_route_here), Modifier.weight(1f), icon = Ic.flag, selected = true) { }
                PButton(stringResource(R.string.map_save_place), Modifier.weight(1f), icon = Ic.bookmark) { }
            }
        }
    }
}
@Composable internal fun TmpOrtePage(vm: MainViewModel) {
    val ctx = LocalContext.current; tmpApp = ctx.applicationContext
    val map = rememberMapState()
    val cam = remember { prop("debug.cam").split("_").map { it.toDouble() } }
    val deep = remember { prop("debug.drive") == "deep" }; val houses = remember { prop("debug.on") == "1" }
    val p = P.c; val ring = p.active.toArgb(); val ground = mapGround(p.dark)
    val green = if (p.dark) 0xFF4ADE80.toInt() else 0xFF3FBF6F.toInt()
    val bolt = remember(green, ground) { spot(ctx, 10f, green, ground, ground, BOLT) }
    val sign = carMark(vm, cam[2], map.bearing, map.tilt, map.moving)
    val car = MapPoint(cam[4], cam[5])
    val shown = remember { PLACES[kind.removePrefix("s").substringBefore(".")] }
    val big = shown?.let { pl -> remember(p.dark) { val d = data(ctx); tmpCircle(ctx, d.getValue("icons").jsonObject.getValue(pl.icon).jsonPrimitive.content, color(d, pl.icon, p.dark), p.dark, 32f) } }
    val pins = CHARGERS.map { MapPin(it, "c$green", bolt) } + MapPin(car, sign.first, sign.second) + listOfNotNull(big?.let { MapPin(shown.at, "tmpbig", it) })
    VectorMap(map, if (deep) wayLines(WAY, ring, ground) else emptyList(), pins, Modifier.fillMaxSize(), deep = true, houses = houses)
    if (shown != null) TmpSheet(shown, kind.endsWith(".week"))
    LaunchedEffect(map.ready) { if (map.ready) { val at = MapPoint(cam[0], cam[1]); if (deep) map.look(at, cam[2], 0.6f, cam[3]) else map.show(at, cam[3]) } }
}
private val CHARGERS = listOf(MapPoint(53.55116, 9.99697), MapPoint(53.55325, 9.99035), MapPoint(53.55010, 9.99420), MapPoint(53.55265, 9.99860))
private val WAY = listOf(MapPoint(53.552019, 9.996597), MapPoint(53.552042, 9.996636), MapPoint(53.552074, 9.996693), MapPoint(53.552375, 9.997213), MapPoint(53.552446, 9.997335), MapPoint(53.552512, 9.997236), MapPoint(53.55267, 9.996994), MapPoint(53.552758, 9.996861), MapPoint(53.55287, 9.996696), MapPoint(53.552932, 9.996581), MapPoint(53.553003, 9.996699), MapPoint(53.553258, 9.997122), MapPoint(53.553881, 9.998128), MapPoint(53.554817, 9.99964), MapPoint(53.554887, 9.999757), MapPoint(53.554911, 9.999799), MapPoint(53.554971, 9.999903), MapPoint(53.555217, 10.000261), MapPoint(53.55533, 10.000413), MapPoint(53.555413, 10.000477), MapPoint(53.555485, 10.000525), MapPoint(53.555521, 10.000547), MapPoint(53.555645, 10.000608), MapPoint(53.555699, 10.000616), MapPoint(53.555765, 10.000615), MapPoint(53.555833, 10.000595), MapPoint(53.555892, 10.000465), MapPoint(53.556055, 10.000127), MapPoint(53.556173, 9.999849), MapPoint(53.556243, 9.999678), MapPoint(53.556337, 9.999425), MapPoint(53.55643, 9.998963), MapPoint(53.556447, 9.998898), MapPoint(53.556482, 9.998783), MapPoint(53.556613, 9.998322), MapPoint(53.556783, 9.997709), MapPoint(53.557011, 9.996876), MapPoint(53.557105, 9.996493), MapPoint(53.557139, 9.996364), MapPoint(53.557311, 9.995615), MapPoint(53.557437, 9.994979), MapPoint(53.55746, 9.994857), MapPoint(53.557565, 9.994306), MapPoint(53.557641, 9.993936), MapPoint(53.557655, 9.993863), MapPoint(53.557704, 9.993624), MapPoint(53.557739, 9.993451), MapPoint(53.55776, 9.99333), MapPoint(53.557781, 9.993199), MapPoint(53.557804, 9.993042), MapPoint(53.55797, 9.991902), MapPoint(53.558049, 9.991349), MapPoint(53.558219, 9.990096), MapPoint(53.558276, 9.989681), MapPoint(53.558292, 9.989566), MapPoint(53.558296, 9.989543), MapPoint(53.558302, 9.989494), MapPoint(53.558314, 9.989307), MapPoint(53.558314, 9.989206), MapPoint(53.558318, 9.989023), MapPoint(53.558318, 9.988934), MapPoint(53.558318, 9.988797), MapPoint(53.558297, 9.988408), MapPoint(53.55827, 9.988013), MapPoint(53.558231, 9.987535), MapPoint(53.558104, 9.985897), MapPoint(53.558043, 9.98516), MapPoint(53.558023, 9.98499), MapPoint(53.558004, 9.984861), MapPoint(53.55798, 9.984734), MapPoint(53.557943, 9.984561), MapPoint(53.557842, 9.98412), MapPoint(53.557825, 9.984053), MapPoint(53.557795, 9.983932), MapPoint(53.557731, 9.983687), MapPoint(53.557613, 9.983774), MapPoint(53.557539, 9.98383), MapPoint(53.55746, 9.983887), MapPoint(53.557135, 9.984128), MapPoint(53.557087, 9.984157), MapPoint(53.55695, 9.984177), MapPoint(53.556599, 9.98421), MapPoint(53.556117, 9.984228), MapPoint(53.555938, 9.984224), MapPoint(53.555857, 9.984225), MapPoint(53.555812, 9.984226), MapPoint(53.555783, 9.984227), MapPoint(53.555665, 9.984252), MapPoint(53.555667, 9.984439), MapPoint(53.555668, 9.984519), MapPoint(53.55567, 9.984698), MapPoint(53.555671, 9.984827), MapPoint(53.555673, 9.985176), MapPoint(53.555672, 9.985471), MapPoint(53.555671, 9.985713), MapPoint(53.555669, 9.98596), MapPoint(53.555665, 9.986194), MapPoint(53.555662, 9.986356), MapPoint(53.555653, 9.986572), MapPoint(53.555641, 9.986847), MapPoint(53.555636, 9.986949))

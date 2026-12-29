package app.plumen.ui
import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.layout.fillMaxSize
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
    return if (kind == "b") d.getValue("b").jsonObject.getValue(d.getValue("groups").jsonObject.getValue(icon).jsonPrimitive.content).jsonObject.getValue(t).jsonPrimitive.content else d.getValue("a").jsonObject.getValue(t).jsonPrimitive.content
}
internal fun tmpOrte(style: String, dark: Boolean): String {
    if (tmpPage != "city" || kind == "0") return style
    val d = data(tmpApp)
    val icons = d.getValue("icons").jsonObject.keys.toList()
    val ink = run {
        // The name has the colour of its symbol.
        val image = d.getValue("layers").jsonArray[1].jsonObject.getValue("layout").jsonObject.getValue("icon-image")
        buildJsonArray { add("match"); add(image); icons.forEach { i -> add("poi_" + i); add(color(d, i, dark)) }; add(d.getValue("a").jsonObject.getValue(if (dark) "dark" else "light").jsonPrimitive.content) }
    }
    val halo = if (dark) "#121418" else "#FBFBFA"
    val more = d.getValue("layers").jsonArray.map { l -> Json.parseToJsonElement(l.toString().let { if (prop("debug.drive") == "deep") it.replace(Regex("\"text-field\":.*?,\"text-font\""), "\"text-field\":\"\",\"text-font\"") else it }.replace("\"@@\"", ink.toString()).replace("@halo", halo)) }
    val all = Json.parseToJsonElement(style).jsonObject
    return JsonObject(all + ("layers" to JsonArray(all.getValue("layers").jsonArray.flatMap { l -> (if (l.jsonObject.getValue("id").jsonPrimitive.content == "lines_dotted") more else emptyList()) + l }))).toString()
}
internal fun tmpPics(ctx: Context, s: Style, dark: Boolean) {
    if (tmpPage != "city" || kind == "0") return
    val d = data(ctx)
    d.getValue("icons").jsonObject.forEach { (name, path) ->
        s.addImage("poi_" + name, mapBitmap(ctx, 21f, 21f) { c ->
            val sc = c.width / 28f; c.scale(sc, sc); c.translate(2f, 2f)
            val p = androidx.core.graphics.PathParser.createPathFromPathData(path.jsonPrimitive.content)
            val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            q.strokeWidth = 5f; q.color = if (dark) 0xFF121418.toInt() else 0xFFFBFBFA.toInt(); c.drawPath(p, q)
            q.strokeWidth = 2f; q.color = android.graphics.Color.parseColor(color(d, name, dark)); c.drawPath(p, q)
        })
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
    val pins = CHARGERS.map { MapPin(it, "c$green", bolt) } + MapPin(car, sign.first, sign.second)
    VectorMap(map, if (deep) wayLines(WAY, ring, ground) else emptyList(), pins, Modifier.fillMaxSize(), deep = true, houses = houses)
    LaunchedEffect(map.ready) { if (map.ready) { val at = MapPoint(cam[0], cam[1]); if (deep) map.look(at, cam[2], 0.6f, cam[3]) else map.show(at, cam[3]) } }
}
private val CHARGERS = listOf(MapPoint(49.48905, 8.46480), MapPoint(49.48585, 8.46565), MapPoint(49.48615, 8.46845), MapPoint(49.48420, 8.47350))
private val WAY = listOf(MapPoint(49.486741, 8.461854), MapPoint(49.486463, 8.4616), MapPoint(49.4862, 8.461361), MapPoint(49.486171, 8.461415), MapPoint(49.486156, 8.461441), MapPoint(49.486016, 8.461803), MapPoint(49.485873, 8.46217), MapPoint(49.485699, 8.462622), MapPoint(49.485664, 8.462711), MapPoint(49.48564, 8.462771), MapPoint(49.485617, 8.46283), MapPoint(49.485549, 8.463005), MapPoint(49.485297, 8.463655), MapPoint(49.485259, 8.463754), MapPoint(49.48466, 8.463187), MapPoint(49.484553, 8.463111), MapPoint(49.48446, 8.463077), MapPoint(49.484328, 8.463039), MapPoint(49.484264, 8.463204), MapPoint(49.484223, 8.46331), MapPoint(49.483573, 8.464971), MapPoint(49.483384, 8.465415), MapPoint(49.483303, 8.465609), MapPoint(49.483291, 8.465639), MapPoint(49.483271, 8.46569), MapPoint(49.483258, 8.465722), MapPoint(49.483234, 8.465783), MapPoint(49.483224, 8.465811), MapPoint(49.483139, 8.46603), MapPoint(49.483083, 8.466173), MapPoint(49.483069, 8.466211), MapPoint(49.483019, 8.466339), MapPoint(49.482947, 8.466523), MapPoint(49.482762, 8.467002), MapPoint(49.482719, 8.467113), MapPoint(49.482687, 8.467195), MapPoint(49.48264, 8.467315), MapPoint(49.482335, 8.468102), MapPoint(49.482299, 8.468195), MapPoint(49.482253, 8.468312), MapPoint(49.482033, 8.468881), MapPoint(49.482011, 8.468938), MapPoint(49.481955, 8.469081), MapPoint(49.48191, 8.469196), MapPoint(49.481687, 8.469773), MapPoint(49.481661, 8.469838), MapPoint(49.481615, 8.469957), MapPoint(49.481582, 8.470043), MapPoint(49.481545, 8.470138), MapPoint(49.481511, 8.470227), MapPoint(49.481362, 8.470609), MapPoint(49.481193, 8.471021), MapPoint(49.481177, 8.471061), MapPoint(49.481125, 8.471184), MapPoint(49.481091, 8.471262), MapPoint(49.4811, 8.471388), MapPoint(49.481104, 8.471416), MapPoint(49.481112, 8.471488), MapPoint(49.481121, 8.471566), MapPoint(49.481243, 8.471685), MapPoint(49.481499, 8.471925), MapPoint(49.481723, 8.472144), MapPoint(49.481811, 8.472232), MapPoint(49.481911, 8.472325), MapPoint(49.481943, 8.472351), MapPoint(49.482028, 8.472425), MapPoint(49.482092, 8.472483), MapPoint(49.482134, 8.472521), MapPoint(49.482187, 8.47257), MapPoint(49.482467, 8.472841), MapPoint(49.482532, 8.472904), MapPoint(49.482638, 8.473007), MapPoint(49.48271, 8.473077), MapPoint(49.482757, 8.473123), MapPoint(49.482829, 8.473194), MapPoint(49.482961, 8.473329), MapPoint(49.483399, 8.473769), MapPoint(49.483477, 8.473847), MapPoint(49.483513, 8.473961), MapPoint(49.48357, 8.474076), MapPoint(49.483609, 8.474168), MapPoint(49.48363, 8.474244), MapPoint(49.48348, 8.474642), MapPoint(49.483419, 8.474796), MapPoint(49.483397, 8.474856), MapPoint(49.483384, 8.474893), MapPoint(49.483358, 8.474961), MapPoint(49.483346, 8.47499), MapPoint(49.483322, 8.475049), MapPoint(49.483042, 8.475773), MapPoint(49.48283, 8.476311), MapPoint(49.482781, 8.476453), MapPoint(49.482745, 8.476623), MapPoint(49.482725, 8.476755), MapPoint(49.482715, 8.476923), MapPoint(49.482716, 8.477074), MapPoint(49.482725, 8.477156), MapPoint(49.482737, 8.477247), MapPoint(49.482788, 8.47746), MapPoint(49.482856, 8.477641), MapPoint(49.482935, 8.477831), MapPoint(49.482964, 8.477846), MapPoint(49.482992, 8.477865), MapPoint(49.483125, 8.478008), MapPoint(49.483234, 8.47811), MapPoint(49.48327, 8.47814), MapPoint(49.483317, 8.478152), MapPoint(49.48339, 8.478174), MapPoint(49.483439, 8.478184), MapPoint(49.483492, 8.478192), MapPoint(49.483538, 8.478193), MapPoint(49.483583, 8.478188), MapPoint(49.483646, 8.478179), MapPoint(49.483704, 8.478162), MapPoint(49.483757, 8.478141), MapPoint(49.483846, 8.478093), MapPoint(49.483948, 8.478005), MapPoint(49.48401, 8.477947), MapPoint(49.48408, 8.477859), MapPoint(49.484159, 8.47773), MapPoint(49.484171, 8.477706))

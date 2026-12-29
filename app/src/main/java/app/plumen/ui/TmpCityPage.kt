package app.plumen.ui
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng

internal var tmpFrame: (() -> Unit)? = null
internal fun tmpProp(n: String) = Runtime.getRuntime().exec(arrayOf("getprop", n)).inputStream.bufferedReader().readText().trim()
internal val tmpKind by lazy { tmpProp("debug.kind") }
internal fun tmpLog(s: String) = android.util.Log.i("TmpCity", s)

@Composable internal fun TmpCityPage() {
    val map = rememberMapState()
    val cam = remember { tmpProp("debug.cam").split("_").map { it.toDouble() } }; val runs = remember { tmpProp("debug.drive").toInt() }
    val c = P.c
    val gold = c.active.toArgb()
    val dot = remember(gold) { android.graphics.Bitmap.createBitmap(66, 66, android.graphics.Bitmap.Config.ARGB_8888).also { b -> val q = android.graphics.Paint(1); q.color = gold; android.graphics.Canvas(b).drawCircle(33f, 33f, 30f, q) } }
    val pins = listOf(MapPin(MapPoint(cam[0], cam[1] - 0.0008), "a$gold", dot), MapPin(MapPoint(cam[0] + 0.0004, cam[1]), "a$gold", dot), MapPin(MapPoint(cam[0] - 0.0003, cam[1] + 0.0005), "a$gold", dot))
    var on by remember { mutableStateOf(tmpKind != "0") }
    if (tmpKind == "t") LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); on = tmpProp("debug.on") != "0" } }
    val lines = wayLines(tmpWay, gold, mapGround(c.dark))
    VectorMap(map, lines, pins, Modifier.fillMaxSize(), deep = true, houses = on)
    LaunchedEffect(map.ready) {
        if (!map.ready) return@LaunchedEffect
        val at = MapPoint(cam[0], cam[1]); map.look(at, cam[2], 0.6f, cam[3])
        val gl = map.map!!; val per = 1.0 / 111320
        kotlinx.coroutines.delay(if (runs == 0) 3600000 else 14000)
        var north0 = 0.0; var east0 = 0.0
        fun ease(north: Double, east: Double, zoom: Double, turn: Double, ms: Int) = gl.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(cam[0] + (north0 + north) * per, cam[1] + (east0 + east) * per / Math.cos(Math.toRadians(cam[0])))).zoom(zoom).bearing(cam[2] + turn).tilt(55.0).build()), ms, false)
        repeat(runs) { n ->
            // The long run goes through a grid of streets, always somewhere new.
            if (runs > 5) { north0 = (n % 6 - 3) * 450.0; east0 = (n / 6 - 2) * 700.0 }
            val gaps = ArrayList<Double>(); var last = System.nanoTime(); tmpFrame = { val t = System.nanoTime(); gaps += (t - last) / 1e6; last = t }
            var ui = 0.0; val clock = launch { var b = System.nanoTime(); while (true) { withFrameNanos { }; val t = System.nanoTime(); ui = maxOf(ui, (t - b) / 1e6); b = t } }
            fun say(part: String) { val s = gaps.drop(1).sorted(); tmpLog("run $tmpKind $n $part fps %.1f median gap %.0f p95 %.0f worst %.0f ui %.0f n %d".format(1000 / s.average(), s[s.size / 2], s[s.size * 95 / 100], s.last(), ui, s.size)); gaps.clear(); ui = 0.0 }
            ease(0.0, 700.0, cam[3], 0.0, 9000); kotlinx.coroutines.delay(9000); say("push")
            ease(0.0, 700.0, cam[3], 90.0, 5000); kotlinx.coroutines.delay(5000); say("turn")
            ease(0.0, 350.0, cam[3] - 1.3, 45.0, 4000); kotlinx.coroutines.delay(4000); say("out")
            ease(0.0, 0.0, cam[3], 0.0, 4000); kotlinx.coroutines.delay(4000); say("in"); clock.cancel(); kotlinx.coroutines.delay(3000)
            if (runs > 5) tmpLog("long $tmpKind $n pss ${android.os.Debug.getPss() / 1024} native ${android.os.Debug.getNativeHeapAllocatedSize() / 1048576}")
        }
        tmpLog("run end"); kotlinx.coroutines.delay(9000)
        gl.easeCamera(CameraUpdateFactory.zoomTo(14.0), 1500); kotlinx.coroutines.delay(9000); tmpLog("left")
    }
}
private val tmpWay = listOf(9.984606, 53.567664, 9.984957, 53.567682, 9.985562, 53.567699, 9.985767, 53.567706, 9.986297, 53.567734, 9.986451, 53.567747, 9.986587, 53.567759, 9.988123, 53.56792, 9.9882, 53.567928, 9.988252, 53.567933, 9.98839, 53.567947, 9.988396, 53.568075, 9.988398, 53.568106, 9.988412, 53.568344, 9.988414, 53.568374, 9.988418, 53.568453, 9.98844, 53.568833, 9.988483, 53.569653, 9.988511, 53.570325, 9.988537, 53.570837, 9.988538, 53.570863, 9.98854, 53.570899, 9.988548, 53.571045, 9.988554, 53.571159, 9.988555, 53.571191, 9.988557, 53.571238, 9.988588, 53.57176, 9.988594, 53.571895, 9.988622, 53.572294, 9.988629, 53.57248, 9.988631, 53.572521, 9.988638, 53.57266, 9.988372, 53.572663, 9.988307, 53.572663, 9.988114, 53.572662, 9.987803, 53.572652, 9.987692, 53.572649, 9.987114, 53.572633, 9.986492, 53.572616, 9.98641, 53.572613, 9.98611, 53.572604, 9.985847, 53.572596, 9.985745, 53.572592, 9.985501, 53.572587, 9.985279, 53.572582, 9.985149, 53.572578, 9.98505, 53.572575, 9.985012, 53.572574, 9.984884, 53.57257, 9.984748, 53.572566, 9.984677, 53.572564, 9.984594, 53.572561, 9.984467, 53.572557, 9.98401, 53.572544, 9.983848, 53.572541, 9.983779, 53.572539, 9.983682, 53.572537, 9.983453, 53.572532, 9.983392, 53.57253, 9.982781, 53.572513, 9.982514, 53.572505, 9.982107, 53.572493, 9.982054, 53.572492, 9.981861, 53.572486, 9.981652, 53.572479, 9.981588, 53.572477, 9.981376, 53.57247, 9.981235, 53.572466, 9.98085, 53.572453, 9.980742, 53.572451, 9.980666, 53.572449, 9.980422, 53.572443, 9.980404, 53.572443, 9.980334, 53.572442, 9.979919, 53.572434, 9.979608, 53.572435, 9.979505, 53.572436, 9.979398, 53.572439, 9.979276, 53.572493, 9.979222, 53.572508, 9.979176, 53.572513, 9.979085, 53.572514, 9.979013, 53.57251, 9.978937, 53.572502, 9.97884, 53.572497, 9.978701, 53.572506, 9.978646, 53.572514, 9.978561, 53.572537, 9.97838, 53.572808, 9.978339, 53.572861, 9.978301, 53.572909, 9.978234, 53.572993, 9.978115, 53.573115, 9.97798, 53.573285, 9.977897, 53.573405, 9.977815, 53.573539, 9.97773, 53.573701, 9.977674, 53.573824, 9.977595, 53.57405, 9.977554, 53.574187, 9.977527, 53.574309, 9.977509, 53.574406, 9.977507, 53.574444, 9.977503, 53.574555, 9.977514, 53.57474, 9.977528, 53.574836, 9.977541, 53.574936, 9.977582, 53.575129, 9.977619, 53.575266, 9.977697, 53.575503, 9.97778, 53.575707, 9.978006, 53.576259, 9.978049, 53.576358, 9.978084, 53.576441, 9.978111, 53.576523, 9.978128, 53.576582, 9.978133, 53.57664, 9.978129, 53.576728, 9.978119, 53.576813, 9.978102, 53.576866, 9.978089, 53.576905, 9.978078, 53.576933, 9.978052, 53.576985, 9.978004, 53.57706, 9.977937, 53.577147, 9.977848, 53.577253, 9.977765, 53.577356, 9.977727, 53.577399, 9.977673, 53.577459, 9.977624, 53.577506, 9.977492, 53.577621, 9.977449, 53.577657, 9.977238, 53.577807, 9.977127, 53.577877, 9.97704, 53.577926, 9.977008, 53.577944, 9.97693, 53.57799, 9.97674, 53.5781, 9.976662, 53.578151, 9.976629, 53.578175, 9.976533, 53.578245, 9.976316, 53.578394, 9.975982, 53.578654, 9.975854, 53.578753, 9.975795, 53.578799, 9.975679, 53.578888, 9.97556, 53.57897, 9.975406, 53.579085, 9.975176, 53.579268).chunked(2).map { MapPoint(it[1], it[0]) }.let { it }

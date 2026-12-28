package app.plumen.ui
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng

@Composable internal fun TmpCityPage() {
    val map = rememberMapState()
    val cam = remember { tmpProp("debug.cam").split("_").map { it.toDouble() } }; val runs = remember { tmpProp("debug.drive").toInt() }
    VectorMap(map, emptyList(), emptyList(), Modifier.fillMaxSize(), deep = true, houses = tmpKind != "0")
    LaunchedEffect(map.ready) {
        if (!map.ready) return@LaunchedEffect
        val at = MapPoint(cam[0], cam[1]); map.look(at, cam[2], 0.6f, cam[3])
        val gl = map.map!!; val per = 1.0 / 111320
        kotlinx.coroutines.delay(if (runs == 0) 600000 else 14000)
        fun ease(north: Double, east: Double, zoom: Double, turn: Double, ms: Int) = gl.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(cam[0] + north * per, cam[1] + east * per / Math.cos(Math.toRadians(cam[0])))).zoom(zoom).bearing(cam[2] + turn).tilt(55.0).build()), ms, false)
        repeat(runs) { n ->
            val gaps = ArrayList<Double>(); var last = System.nanoTime(); tmpFrame = { val t = System.nanoTime(); gaps += (t - last) / 1e6; last = t }
            var ui = 0.0; val clock = launch { var b = System.nanoTime(); while (true) { withFrameNanos { }; val t = System.nanoTime(); ui = maxOf(ui, (t - b) / 1e6); b = t } }
            fun say(part: String) { val s = gaps.drop(1).sorted(); tmpLog("run $tmpKind $n $part fps %.1f median gap %.0f p95 %.0f worst %.0f ui %.0f n %d".format(1000 / s.average(), s[s.size / 2], s[s.size * 95 / 100], s.last(), ui, s.size)); gaps.clear(); ui = 0.0 }
            ease(0.0, 700.0, cam[3], 0.0, 9000); kotlinx.coroutines.delay(9000); say("push")
            ease(0.0, 700.0, cam[3], 90.0, 5000); kotlinx.coroutines.delay(5000); say("turn")
            ease(0.0, 350.0, cam[3] - 1.3, 45.0, 4000); kotlinx.coroutines.delay(4000); say("out")
            ease(0.0, 0.0, cam[3], 0.0, 4000); kotlinx.coroutines.delay(4000); say("in"); clock.cancel(); kotlinx.coroutines.delay(3000)
        }
        tmpLog("run end")
    }
}

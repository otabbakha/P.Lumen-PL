package app.plumen.ui

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import app.plumen.data.Currency
import app.plumen.data.Units

/** Mono line-art icons (24×24, 2 px stroke), tinted at the call site. No emoji anywhere. */
object Ic {
    private fun line(name: String, vararg paths: String): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        paths.forEach {
            b.addPath(
                pathData = addPathNodes(it),
                stroke = SolidColor(androidx.compose.ui.graphics.Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    /** Own drawing with its own box size and line widths. */
    private fun drawn(name: String, box: Float, vararg paths: Pair<String, Float>): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, box, box)
        paths.forEach { (d, w) ->
            b.addPath(
                pathData = addPathNodes(d), stroke = SolidColor(androidx.compose.ui.graphics.Color.Black), strokeLineWidth = w,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    private fun solid(name: String, box: Float, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, box, box).addPath(pathData = addPathNodes(path), fill = SolidColor(androidx.compose.ui.graphics.Color.Black)).build()

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"

    const val CAR_BODY = "M4.8 17H3.2a1 1 0 0 1-1-1v-2.6c0-.6.4-1.1 1-1.2l2.3-.5 2.6-3.2c.4-.5 1-.8 1.6-.8h5.6c.6 0 1.1.3 1.5.7l3 3.3 1.8.5c.6.2 1 .7 1 1.3V16a1 1 0 0 1-1 1h-1.4"
    const val CAR_LINES = "M9.2 17h5.6M8.6 11.7h9.2M13 8.7v3"
    val car = line("car", CAR_BODY, CAR_LINES, circle(7f, 17f, 2f), circle(17f, 17f, 2f)) // SUV side view
    /** Warning triangle with a car seen from the front, for 44 dp. */
    val noCar = drawn(
        "noCar", 44f, "M22 5L41.5 38.5H2.5Z" to 1.8f, "M13.5 31.5v-4l2.2-4.6h12.6l2.2 4.6v4M13.5 28h17M13.5 31.5h17" to 1.8f,
        circle(17f, 33f, 1.4f) + circle(27f, 33f, 1.4f) to 1.8f,
    )
    val nav = line("nav", "M3 11l18-8-8 18-2-8z")
    val help = line("help", circle(12f, 12f, 9f), "M9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.7.3-1 .9-1 1.7", "M12 17v.1")
    val stats = line("stats", "M4 20V10", "M10 20V4", "M16 20v-7", "M22 20H2")
    val trips = line("trips", circle(6f, 19f, 2f), circle(18f, 5f, 2f), "M8 19h7.5a3.5 3.5 0 0 0 0-7h-7a3.5 3.5 0 0 1 0-7H16") // same as route
    val settings = line("settings", circle(12f, 12f, 3f), "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z") // gear (Lucide, ISC)
    val cloudOff = line("cloudOff", "M7 18h10.5a4 4 0 0 0 1-7.9A6 6 0 0 0 8 8.2M5.2 9.6A4.5 4.5 0 0 0 7 18", "M3 3l18 18")
    val wifi = line("wifi", "M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0", circle(12f, 19.5f, 0.8f))
    val sliders = line("sliders", "M4 7h10M18 7h2M4 17h4M12 17h8", circle(16f, 7f, 2f), circle(10f, 17f, 2f))
    val arrowDown = line("arrowDown", "M12 5v14", "M6 13l6 6 6-6")
    val arrowUp = line("arrowUp", "M12 19V5", "M6 11l6-6 6 6")
    val equal = line("equal", "M5 9h14M5 15h14")
    val chevron = line("chevron", "M9 6l6 6-6 6")
    val down = line("down", "M6 9l6 6 6-6")
    val phone = line("phone", "M6.5 3.5h3l1.5 4.5-2.200 1.500a12 12 0 0 0 5.700 5.700l1.500-2.200 4.500 1.500v3a2 2 0 0 1-2.200 2A17 17 0 0 1 4.500 5.700a2 2 0 0 1 2-2.200z")
    val back = line("back", "M15 6l-6 6 6 6")
    val fan = line("fan", circle(12f, 12f, 2f), "M12 10c0-4 1-7 4-7s2 5-2 7", "M14 12c4 0 7 1 7 4s-5 2-7-2", "M12 14c0 4-1 7-4 7s-2-5 2-7", "M10 12c-4 0-7-1-7-4s5-2 7 2")
    val bolt = line("bolt", "M13 2L4 14h7l-1 8 9-12h-7z")
    val refresh = line("refresh", "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", "M3 3v5h5")
    val pin = line("pin", "M12 21s-7-6-7-11a7 7 0 0 1 14 0c0 5-7 11-7 11z", circle(12f, 10f, 2.5f))
    val road = drawn("road", 48f, "M14 42L21 8M34 42L27 8" to 2f, "M24 12v4M24 21v5M24 31v7" to 2.4f, "M6 42h36" to 1.6f)
    /** The instrument display of the car: a wide housing with the number in the middle. */
    val cockpit = drawn(
        "cockpit", 24f, "M2 17.5L4 9.5Q4.6 7 7 7h10q2.4 0 3 2.5l2 8" to 1.8f, "M1.5 17.5h21" to 1.8f,
        "M6.6 9.8h10.8l1.6 5H5z" to 1.8f, "M11 11.6h2v1.8h-2z" to 1.8f,
    )
    val pen = line("pen", "M4 20h4L19 9l-4-4L4 16z", "M13.5 6.5l4 4")
    val clock = line("clock", circle(12f, 12f, 9f), "M12 7v5l3 2")
    val wrench = line("wrench", "M14.7 6.3a4 4 0 0 0-5.4 5.4L3 18l3 3 6.3-6.3a4 4 0 0 0 5.4-5.4l-2.5 2.5-2.4-.6-.6-2.4z")
    val brakeDisc = line("brakeDisc", circle(12f, 12f, 8f), circle(12f, 12f, 2.5f), "M4.5 8.5A8.5 8.5 0 0 1 9 3.8")
    val tyre = line("tyre", circle(12f, 12f, 9f), circle(12f, 12f, 4f), "M12 3v5M12 16v5M3 12h5M16 12h5")
    val snowflake = line("snowflake", "M12 2v20M4.9 6.5l14.2 11M19.1 6.5L4.9 17.5", "M9 4l3 2 3-2M9 20l3-2 3 2")
    val inspection = line("inspection", "M8 4h8v3H8z", "M6 5H5v16h14V5h-1", "M9 14l2 2 4-4")
    val brakeFluid = line("brakeFluid", "M12 3s5 5.5 5 9.5a5 5 0 0 1-10 0C7 8.5 12 3 12 3z", "M10 13.5h4")
    val oil = line("oil", "M12 3s6 6.5 6 11a6 6 0 0 1-12 0c0-4.5 6-11 6-11z")
    val dots = line("dots", circle(6f, 12f, 1.3f), circle(12f, 12f, 1.3f), circle(18f, 12f, 1.3f))
    val spark = line("spark", "M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z")
    val alert = line("alert", "M12 3l10 18H2z", "M12 10v5", "M12 18h.01")
    val plug = line("plug", "M9 2v6M15 2v6", "M6 8h12v4a6 6 0 0 1-12 0z", "M12 18v4")
    val fuel = line("fuel", "M4 21V5a2 2 0 0 1 2-2h6a2 2 0 0 1 2 2v16", "M3 21h12", "M14 9h2a2 2 0 0 1 2 2v5a2 2 0 0 0 4 0V8l-3-3", "M7 8h4")
    val battery = line("battery", "M7 6h10a6 6 0 0 1 0 12H7a6 6 0 0 1 0-12z", "M7 10.5h4a1.5 1.5 0 0 1 0 3H7a1.5 1.5 0 0 1 0-3z") // thick pill like One UI 8, no nub
    val batteryHeart = line("batteryHeart", "M4 7h13a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2z", "M22 10.5v3", "M10.5 15.2s-3-1.8-3-3.9a1.5 1.5 0 0 1 3-.6 1.5 1.5 0 0 1 3 .6c0 2.1-3 3.9-3 3.9z")
    val storage = line("storage", "M4 6c0-1.7 3.6-3 8-3s8 1.3 8 3-3.6 3-8 3-8-1.3-8-3z", "M4 6v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6", "M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3")
    val globe = line("globe", circle(12f, 12f, 9f), "M3 12h18", "M12 3c2.5 2.5 3.8 5.5 3.8 9s-1.3 6.5-3.8 9c-2.5-2.5-3.8-5.5-3.8-9S9.5 5.5 12 3z")
    val send = line("send", "M22 2L11 13", "M22 2l-7 20-4-9-9-4z")
    val eye = line("eye", "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z", circle(12f, 12f, 3f))
    val zip = line("zip", "M6 2h9l5 5v15H6z", "M14 2v6h6", "M10 6h2M10 9h2M10 12h2", "M10 15h2v3h-2z")
    val link = line("link", "M10 14a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-1 1", "M14 10a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l1-1")
    val remote = line("remote", "M5 12a7 7 0 0 1 14 0", "M8.5 12a3.5 3.5 0 0 1 7 0", "M12 12v9")
    val cloud = line("cloud", "M7 18h10a4 4 0 0 0 .5-8A6 6 0 0 0 6 9a4.5 4.5 0 0 0 1 9z")
    val image = line("image", "M3 5h18v14H3z", circle(8.5f, 9.5f, 1.5f), "M21 15l-5-5L5 19")
    val euro = line("euro", "M18 7a7 7 0 1 0 0 10", "M4 10h10M4 14h10")
    val pound = line("pound", "M16 6.5A4 4 0 0 0 9 9v11", "M6 20h12", "M6 13h8")
    /** The sign of the chosen currency. */
    val money get() = moneyIcon(Units.currency)
    fun moneyIcon(c: Currency) = when (c) { Currency.EUR -> euro; Currency.GBP -> pound }
    /** Average (a circle with a slash). */
    val average = line("average", circle(12f, 12f, 7f), "M5 19L19 5")
    val bell = line("bell", "M6 16V11a6 6 0 0 1 12 0v5l2 2H4z", "M10 21h4")
    val app = line("app", "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z")
    val download = line("download", "M12 3v12", "M7 10l5 5 5-5", "M4 21h16")
    val layers = line("layers", "M12 3l9 5-9 5-9-5z", "M3 13l9 5 9-5")
    val copy = line("copy", "M9 9h11v11H9z", "M5 15H4V4h11v1")
    val leaf = line("leaf", "M5 19c0-9 6-14 15-14 0 9-5 15-14 15", "M5 19l7-7")
    val calendar = line("calendar", "M4 5h16v16H4z", "M4 10h16", "M8 3v4M16 3v4")
    val gauge = line("gauge", "M4 18a9 9 0 1 1 16 0", "M12 14l4-5")
    val thermo = line("thermo", "M14 14V5a2 2 0 0 0-4 0v9a4 4 0 1 0 4 0z")
    val check = line("check", "M5 12l5 5 9-10")
    val trash = line("trash", "M4 7h16", "M9 7V4h6v3", "M6 7l1 13h10l1-13")
    val close = line("close", "M6 6l12 12M18 6L6 18")
    val cloudSun = line("cloudSun", "M12 4v1.5M5.6 6.6l1 1M18.4 6.6l-1 1M3.5 12H5", "M8.5 11.5a3.5 3.5 0 0 1 6.6-1.6", "M9 20h8a3.5 3.5 0 0 0 .4-7A5 5 0 0 0 8 13.5 3.3 3.3 0 0 0 9 20z")
    val expand = line("expand", "M4 9V4h5", "M20 9V4h-5", "M4 15v5h5", "M20 15v5h-5")
    val info = line("info", circle(12f, 12f, 9f), "M12 11v5.5", "M12 7.6v.2")
    val battery12v = line("battery12v", "M3 7h18v12H3z", "M7 7V5h3v2", "M14 7V5h3v2", "M7 13h3", "M15.5 11.5v3M14 13h3")

    // Parts of the animated round buttons (drawn on top of each other, each animated on its own).
    val remoteBase = line("remote_base", circle(12f, 13f, 1.2f), "M12 14.2V21")
    val remoteWave1 = line("remote_w1", "M8.5 10.3a4.8 4.8 0 0 1 7 0")
    val remoteWave2 = line("remote_w2", "M5.8 7.4a8.6 8.6 0 0 1 12.4 0")
    val hornBody = line("horn_body", "M4 9v6h3l5 4V5L7 9z")
    val hornWave1 = line("horn_w1", "M16 9a4 4 0 0 1 0 6")
    val hornWave2 = line("horn_w2", "M19 6a8 8 0 0 1 0 12")
    val lightsLamp = line("lights_lamp", "M10 6c-4 0-6 2.7-6 6s2 6 6 6c1.5 0 2-1 2-6s-.5-6-2-6z")
    val lightsBeams = line("lights_beams", "M15 8h6M15 12h6M15 16h6")
    val horn = line("horn", "M4 9v6h3l5 4V5L7 9z", "M16 9a4 4 0 0 1 0 6", "M19 6a8 8 0 0 1 0 12")
    val lights = line("lights", "M10 6c-4 0-6 2.7-6 6s2 6 6 6c1.5 0 2-1 2-6s-.5-6-2-6z", "M15 8h6M15 12h6M15 16h6")
    val lock = line("lock", "M5 11h14v10H5z", "M8 11V7a4 4 0 0 1 8 0v4", "M12 15v2")
    val unlock = line("unlock", "M5 11h14v10H5z", "M8 11V7a4 4 0 0 1 7.5-2", "M12 15v2")
    val batteryOutline = line("batteryOutline", "M7 6h10a6 6 0 0 1 0 12H7a6 6 0 0 1 0-12z")
    val route = line("route", circle(6f, 19f, 2f), circle(18f, 5f, 2f), "M8 19h7.5a3.5 3.5 0 0 0 0-7h-7a3.5 3.5 0 0 1 0-7H16")
    val home = line("home", "M3 11l9-7 9 7", "M5 10v10h14V10", "M10 20v-5h4v5")
    val building = line("building", "M4 21V5l8-3v19", "M12 8l8 3v10", "M2 21h20", "M7 8h2M7 12h2M7 16h2M15 13h2M15 17h2")
    val work = line("work", "M3 8h18v12H3z", "M9 8V5h6v3", "M3 13h18") // briefcase
    val locate = line("locate", circle(12f, 12f, 3f), "M12 2v3M12 19v3M2 12h3M19 12h3", circle(12f, 12f, 7f))
    val doc = line("doc", "M6 3h9l4 4v14H6z", "M14 3v5h5", "M9 12h7M9 16h7")
    val minus = line("minus", "M5 12h14")
    val plus = line("plus", "M12 5v14M5 12h14")
    val bookmark = line("bookmark", "M6 3h12v18l-6-4-6 4z")
    val crosshair = line("crosshair", circle(12f, 12f, 8f), "M12 2v4M12 18v4M2 12h4M18 12h4")
    /** Map pin as in the map tab icon (teardrop with a dot). */
    const val DROP_PIN = "M12 14.5s-4.2-3.6-4.2-6.8a4.2 4.2 0 0 1 8.4 0c0 3.2-4.2 6.8-4.2 6.8z"
    val map = line("map", "M9 4L3 6v14l6-2 6 2 6-2V4l-6 2z", "M9 4v14", "M15 6v14") // folded map
    val search = line("search", circle(11f, 11f, 7f), "M20 20l-4-4")
    val star = line("star", "M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z")
    val flag = line("flag", "M5 21V4", "M5 4h11l-2 4 2 4H5")
    val coins = line("coins", "M3 7a6 2.5 0 1 0 12 0a6 2.5 0 1 0-12 0", "M3 7v4c0 1.4 2.7 2.5 6 2.5s6-1.1 6-2.5V7", "M9 16.5c0 1.4 2.7 2.5 6 2.5s6-1.1 6-2.5v-4c0-1.2-2-2.2-4.6-2.4")
    val ruler = line("ruler", "M3 15l12-12 6 6-12 12z", "M7 11l2 2", "M10 8l2 2", "M13 5l2 2")
    val fingerprint = line("fingerprint", "M7 11a5 5 0 0 1 10 0v2", "M12 11v5a6 6 0 0 1-1 3", "M9 13v1a9 9 0 0 1-1 4", "M15 14a12 12 0 0 1-.7 4", "M4.5 9a8 8 0 0 1 15 0", "M19.5 13v-1")
    val shield = line("shield", "M12 3l7 3v5c0 4.5-3 8.5-7 10-4-1.5-7-5.5-7-10V6z")
    val heart = line("heart", "M12 20s-7-4.4-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.6-7 10-7 10z")
    /** Drawn in a square of [HEART_BOX]. */
    const val HEART = "M6 10.9S.6 7.8.6 4.2A2.7 2.7 0 0 1 6 3.4a2.7 2.7 0 0 1 5.4.8C11.4 7.8 6 10.9 6 10.9z"
    const val HEART_BOX = 12f
    /** Filled, for inside the battery of the battery health. */
    val heartFull = solid("heartFull", HEART_BOX, HEART)
    val archive = line("archive", "M4 7h16v13H4z", "M3 4h18v3H3z", "M10 11h4")
    val upload = line("upload", "M12 15V4", "M8 8l4-4 4 4", "M5 15v4h14v-4")
    val bug = line("bug", "M8 9a4 4 0 0 1 8 0v6a4 4 0 0 1-8 0z", "M12 13v6", "M4 12h4M16 12h4M5 7l3 2M19 7l-3 2M5 18l3-2M19 18l-3-2")
    val mountain = line("mountain", "M2 20l7-12 4 6 3-4 6 10z")
    /** What is near a charging station; the first four are from Lucide (ISC). */
    val toilet = line("toilet", "M7 12h13a1 1 0 0 1 1 1a5 5 0 0 1-5 5h-.6a.5.5 0 0 0-.42.77l1.54 2.46a.5.5 0 0 1-.42.77H5.4a.5.5 0 0 1-.42-.77L7 18", "M8 18a5 5 0 0 1-5-5V4a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v8")
    val cutlery = line("cutlery", "M3 2v7c0 1.1.9 2 2 2h4a2 2 0 0 0 2-2V2", "M7 2v20", "M21 15V2a5 5 0 0 0-5 5v6c0 1.1.9 2 2 2h3Zm0 0v7")
    val cup = line("cup", "M10 2v2", "M14 2v2", "M6 2v2", "M16 8a1 1 0 0 1 1 1v8a4 4 0 0 1-4 4H7a4 4 0 0 1-4-4V9a1 1 0 0 1 1-1h14a4 4 0 1 1 0 8h-1")
    val cart = line("cart", circle(8f, 21f, 1f), circle(19f, 21f, 1f), "M2.05 2.05h2l2.66 12.42a2 2 0 0 0 2 1.58h9.78a2 2 0 0 0 1.95-1.57l1.65-7.43H5.12")
    val picnic = line("picnic", "M4 5h16M4 9.5h16M2 14h20M5 14v6M19 14v6M5 5v9M19 5v9")
    val swing = line("swing", "M6 21L9 3h6l3 18M7 3h10M10.5 3v11M13.5 3v11M9.5 14h5")
}

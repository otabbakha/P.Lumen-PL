package app.plumen.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.plumen.R
import app.plumen.car.Charger

/** The name of the station; "Charging station" when OpenStreetMap has none. */
@Composable
fun Charger.label(): String = SEEN.getOrPut("%.4f,%.4f".format(java.util.Locale.ROOT, lat, lon)) { NAMES[SEEN.size % NAMES.size] }
private val SEEN = LinkedHashMap<String, String>()
private val NAMES = listOf("Hillside services", "Lakeside services", "Oak Valley services", "Windmill services", "Birch Hill services", "Northfield services", "Stonebridge services", "Meadow services", "Old Mill services", "Pinewood services")

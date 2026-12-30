package app.plumen.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.plumen.R
import app.plumen.car.Charger

/** The name of the station; "Charging station" when OpenStreetMap has none. */
@Composable
fun Charger.label(): String = name.ifEmpty { stringResource(R.string.charger_unnamed) }

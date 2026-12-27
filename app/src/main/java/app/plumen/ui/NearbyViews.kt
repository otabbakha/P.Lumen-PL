package app.plumen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plumen.R
import app.plumen.car.Nearby

private val Nearby.icon: ImageVector get() = when (this) {
    Nearby.TOILETS -> Ic.toilet
    Nearby.FOOD -> Ic.cutlery
    Nearby.CAFE -> Ic.cup
    Nearby.SHOP -> Ic.cart
    Nearby.SEATING -> Ic.picnic
    Nearby.PLAYGROUND -> Ic.swing
}

private val Nearby.word: Int get() = when (this) {
    Nearby.TOILETS -> R.string.near_toilets
    Nearby.FOOD -> R.string.near_food
    Nearby.CAFE -> R.string.near_cafe
    Nearby.SHOP -> R.string.near_shop
    Nearby.SEATING -> R.string.near_seating
    Nearby.PLAYGROUND -> R.string.near_playground
}

/** What is near a charging station, as symbols that grow with the text, [words] beside them. Nothing entered: nothing shown. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearbyLine(near: List<Nearby>, modifier: Modifier = Modifier, words: Boolean = false) {
    if (near.isEmpty()) return
    val size = with(LocalDensity.current) { 15.sp.toDp() }
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(if (words) 12.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        near.forEach {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(it.icon, if (words) null else stringResource(it.word), tint = P.c.muted, modifier = Modifier.size(size))
                if (words) { Spacer(Modifier.width(4.dp)); Txt(stringResource(it.word), size = 12, color = P.c.muted) }
            }
        }
    }
}

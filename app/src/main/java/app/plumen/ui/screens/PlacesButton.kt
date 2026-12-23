package app.plumen.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.domain.MyPlace
import app.plumen.ui.Divider
import app.plumen.ui.DotSpinner
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.Txt

/** Round button that grows into the list of saved places. [busy]: a route to one of them is being planned. */
@Composable
internal fun PlacesButton(places: List<MyPlace>, open: Boolean, busy: Boolean, maxList: Dp, onOpen: (Boolean) -> Unit, onAdd: () -> Unit, onPick: (MyPlace) -> Unit) {
    val p = P.c
    val name = stringResource(R.string.set_places)
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val edge by animateColorAsState(if (pressed) p.silver else p.border, tween(200), label = "edge")
    Grows(
        open, edge, name, onClose = { onOpen(false) },
        button = {
            Box(
                Modifier.fillMaxSize().clip(CircleShape).clickable(touch, null, enabled = !busy, role = Role.Button) { onOpen(true) }.semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) { if (busy) DotSpinner(22.dp, p.gold) else Icon(Ic.building, null, tint = p.text, modifier = Modifier.size(22.dp)) }
        },
    ) {
        Column(Modifier.heightIn(max = maxList).verticalScroll(rememberScrollState())) {
            if (places.isEmpty()) Txt(stringResource(R.string.places_none), size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
            places.forEach { pl ->
                PlaceRow(placeIcon(pl.kind), placeName(pl), pl.address.ifBlank { null }, p.muted) { onPick(pl) }
                Divider()
            }
            PlaceRow(Ic.plus, stringResource(R.string.place_add), null, p.active, onAdd)
        }
    }
}

@Composable
private fun PlaceRow(icon: ImageVector, name: String, address: String?, color: Color, onClick: () -> Unit) {
    val p = P.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 9.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).border(1.5.dp, if (color == p.active) color else p.border, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(name, size = 15, maxLines = 1)
            if (address != null) Txt(address, size = 12, color = p.muted, maxLines = 1)
        }
    }
}

package app.plumen.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.plumen.R
import app.plumen.data.AppSettings
import app.plumen.data.Currency
import app.plumen.data.PriceMode
import app.plumen.ui.Divider
import app.plumen.ui.Field
import app.plumen.ui.Fmt
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.StepButton
import app.plumen.ui.TimeWheelDialog
import app.plumen.ui.Txt
import app.plumen.ui.rememberAnimationsOff
import kotlin.math.roundToInt

private const val FULL_KWH = 40.0

/** One cent more or less; no price is below zero. */
internal fun stepped(price: Double, cents: Int): Double = ((price * 100).roundToInt() + cents).coerceIn(0, 999) / 100.0

/** What electricity costs at home, and whether that changes during the day. */
@Composable
internal fun ColumnScope.PriceStep(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val p = P.c
    val first = remember { s.electricityPrice }
    var typing by remember { mutableStateOf(false) }
    var typingLow by remember { mutableStateOf(false) }
    var from by remember { mutableStateOf(false) }
    var to by remember { mutableStateOf(false) }

    SectionLabel(stringResource(R.string.st_price_label))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        StepButton(Ic.minus, stringResource(R.string.st_price_down), enabled = s.electricityPrice > 0, size = 48.dp) { onChange { it.copy(electricityPrice = stepped(it.electricityPrice, -1)) } }
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.st_price_enter), role = Role.Button) { typing = true }.padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            Txt(Fmt.n(s.electricityPrice, 2), size = 32, weight = FontWeight.SemiBold, modifier = Modifier.alignByBaseline())
            Spacer(Modifier.width(6.dp))
            Txt(Fmt.priceUnit(), size = 15, color = p.muted, modifier = Modifier.alignByBaseline())
        }
        StepButton(Ic.plus, stringResource(R.string.st_price_up), enabled = s.electricityPrice < 9.99, size = 48.dp) { onChange { it.copy(electricityPrice = stepped(it.electricityPrice, 1)) } }
    }
    // The example moves a little when the price changes.
    val still = rememberAnimationsOff()
    val bump = remember { Animatable(1f) }
    LaunchedEffect(s.electricityPrice) { if (!still && s.electricityPrice != first) { bump.snapTo(1.06f); bump.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f)) } }
    Text(
        boldIn(LocalContext.current.getString(R.string.st_price_full), Fmt.money(s.electricityPrice * FULL_KWH)),
        color = p.muted, fontSize = 14.sp, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).graphicsLayer { scaleX = bump.value; scaleY = bump.value },
    )
    Spacer(Modifier.height(6.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OptionRow(stringResource(R.string.st_same), null, s.priceMode == PriceMode.FIXED) { onChange { it.copy(priceMode = PriceMode.FIXED) } }
        OptionRow(stringResource(R.string.st_night), stringResource(R.string.st_night_sub), s.priceMode == PriceMode.TARIFF) { onChange { it.copy(priceMode = PriceMode.TARIFF) } }
        if (s.priceMode == PriceMode.TARIFF) Column(
            Modifier.fillMaxWidth().padding(start = 24.dp).clip(RoundedCornerShape(14.dp)).background(p.card).border(1.dp, p.border, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(R.string.st_from), size = 14, color = p.muted, modifier = Modifier.weight(1f))
                ValueBox(clock(s.lowFrom)) { from = true }
                Txt(stringResource(R.string.st_to), size = 14, color = p.muted, modifier = Modifier.padding(horizontal = 8.dp))
                ValueBox(clock(s.lowTo)) { to = true }
            }
            Divider()
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(R.string.st_low), size = 14, color = p.muted, modifier = Modifier.weight(1f))
                ValueBox(Fmt.n(s.lowPrice, 2) + " " + Fmt.priceUnit()) { typingLow = true }
            }
        }
        // The exchange price exists in euros and for two countries.
        if (s.priceMode == PriceMode.DYNAMIC || s.currency == Currency.EUR && s.country in setOf("de", "at")) {
            OptionRow(stringResource(R.string.st_hourly), stringResource(R.string.st_hourly_sub), s.priceMode == PriceMode.DYNAMIC) { onChange { it.copy(priceMode = PriceMode.DYNAMIC) } }
            if (s.priceMode == PriceMode.DYNAMIC) Txt(stringResource(R.string.price_dynamic_note), size = 12, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
    Spacer(Modifier.height(16.dp))
    Explain(stringResource(R.string.st_price_what, Fmt.money(first)), stringResource(R.string.st_price_why))

    if (typing) PriceDialog(s.electricityPrice, { typing = false }) { v -> onChange { it.copy(electricityPrice = v) } }
    if (typingLow) PriceDialog(s.lowPrice, { typingLow = false }) { v -> onChange { it.copy(lowPrice = v) } }
    if (from) TimeWheelDialog(stringResource(R.string.st_from), s.lowFrom / 60, s.lowFrom % 60, onDismiss = { from = false }) { h, m, _ -> from = false; onChange { it.copy(lowFrom = h * 60 + m) } }
    if (to) TimeWheelDialog(stringResource(R.string.st_until), s.lowTo / 60, s.lowTo % 60, onDismiss = { to = false }) { h, m, _ -> to = false; onChange { it.copy(lowTo = h * 60 + m) } }
}

private fun clock(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)

@Composable
private fun ValueBox(text: String, onClick: () -> Unit) {
    val p = P.c
    Txt(
        text, size = 14, weight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, p.border, RoundedCornerShape(10.dp)).background(p.surface)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
    )
}

/** A price typed in, for those whose bill has another number than a few cents away. */
@Composable
private fun PriceDialog(price: Double, onDismiss: () -> Unit, onSave: (Double) -> Unit) = Dialog(onDismiss) {
    val p = P.c
    val shape = RoundedCornerShape(24.dp)
    var text by remember { mutableStateOf(Fmt.n(price, 2)) }
    val value = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..9.99 }
    Column(Modifier.fillMaxWidth().clip(shape).background(p.card).border(1.dp, p.border, shape).padding(18.dp)) {
        Txt(stringResource(R.string.st_price_enter), size = 18, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Field(text, { text = it }, stringResource(R.string.price_electricity, Fmt.priceUnit()), number = true)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(stringResource(R.string.cancel), Modifier.weight(1f), onClick = onDismiss)
            PButton(stringResource(R.string.save), Modifier.weight(1f), main = true, enabled = value != null) { value?.let(onSave); onDismiss() }
        }
    }
}

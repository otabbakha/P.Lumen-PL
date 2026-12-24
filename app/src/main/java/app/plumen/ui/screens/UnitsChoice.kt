package app.plumen.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.api.Brands
import app.plumen.data.Currency
import app.plumen.data.DistanceUnit
import app.plumen.data.Units
import app.plumen.data.unitsFor
import app.plumen.data.withCurrency
import app.plumen.ui.Card
import app.plumen.ui.Ic
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.Segmented
import app.plumen.ui.Sheet
import app.plumen.ui.SheetCard
import app.plumen.ui.Txt

@StringRes
internal fun distanceName(d: DistanceUnit = Units.distance): Int = when (d) {
    DistanceUnit.KM -> R.string.kilometres
    DistanceUnit.MILES -> R.string.miles
}

@StringRes
private fun currencyName(c: Currency): Int = when (c) {
    Currency.EUR -> R.string.currency_euro
    Currency.GBP -> R.string.currency_pound
}

private fun shownAs(d: DistanceUnit, separator: String) = listOf(d.short, d.speed, d.useLong).joinToString(separator)
private fun perKwh(c: Currency) = c.cent + "/kWh"

private fun MainViewModel.setDistance(d: DistanceUnit) = update { it.copy(distanceUnit = d, unitsChosen = true) }
private fun MainViewModel.setCurrency(c: Currency) = update { it.withCurrency(c).copy(unitsChosen = true) }

/** Distance and currency at the top of the prices page. */
@Composable
internal fun UnitsChoice(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    SectionLabel(stringResource(R.string.distance))
    Segmented(DistanceUnit.entries.map { it to stringResource(distanceName(it)) }, s.distanceUnit) { vm.setDistance(it) }
    SheetNote(stringResource(R.string.units_shown_as, s.distanceUnit.short, s.distanceUnit.speed, s.distanceUnit.useLong) + " " + stringResource(R.string.units_saved_km))
    Spacer(Modifier.height(14.dp))
    SectionLabel(stringResource(R.string.currency))
    Segmented(Currency.entries.map { it to it.symbol + " " + stringResource(currencyName(it)) }, s.currency) { vm.setCurrency(it) }
    SheetNote(stringResource(R.string.currency_note))
    Spacer(Modifier.height(14.dp))
}

/** The units that come with the country of the account, during the setup. */
@Composable
internal fun UnitsCard(vm: MainViewModel) {
    val p = P.c
    val s by vm.settings.collectAsStateWithLifecycle()
    val country = Brands.byId(s.brandId).countryOrDefault(s.country)
    var open by remember { mutableStateOf(false) }
    // They follow the country until the user chooses.
    LaunchedEffect(country, s.unitsChosen) {
        if (s.unitsChosen) return@LaunchedEffect
        val (d, c) = unitsFor(country)
        if (s.distanceUnit != d || s.currency != c) vm.update { it.withCurrency(c).copy(distanceUnit = d) }
    }
    Spacer(Modifier.height(20.dp))
    SectionLabel(stringResource(R.string.units))
    Card(padding = 14.dp) {
        Txt(stringResource(if (s.unitsChosen) R.string.units_chosen else R.string.units_by_account), size = 14, color = p.muted)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            UnitTile(Ic.ruler, stringResource(distanceName(s.distanceUnit)), shownAs(s.distanceUnit, ", "), Modifier.weight(1f))
            UnitTile(Ic.moneyIcon(s.currency), s.currency.symbol + " " + stringResource(currencyName(s.currency)), perKwh(s.currency), Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        PButton(stringResource(R.string.change), Modifier.fillMaxWidth()) { open = true }
    }
    SheetNote(stringResource(R.string.units_later))
    if (open) UnitsSheet(vm) { open = false }
}

@Composable
private fun UnitTile(icon: ImageVector, name: String, sub: String, modifier: Modifier) {
    val p = P.c
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(p.surface).padding(12.dp)) {
        Icon(icon, null, tint = p.active, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(6.dp))
        Txt(name, size = 16, weight = FontWeight.SemiBold, maxLines = 1)
        Txt(sub, size = 12, color = p.muted)
    }
}

/** Both choices as lists, so that more units can join them. */
@Composable
private fun UnitsSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    Sheet(stringResource(R.string.units), onDismiss) {
        SectionLabel(stringResource(R.string.distance))
        SheetCard(Modifier.selectableGroup()) {
            DistanceUnit.entries.forEach { d -> row { UnitRow(stringResource(distanceName(d)), shownAs(d, ", "), d == s.distanceUnit) { vm.setDistance(d) } } }
        }
        Spacer(Modifier.height(12.dp))
        SectionLabel(stringResource(R.string.currency))
        SheetCard(Modifier.selectableGroup()) {
            Currency.entries.forEach { c -> row { UnitRow(c.symbol + " " + stringResource(currencyName(c)), perKwh(c), c == s.currency) { vm.setCurrency(c) } } }
        }
        SheetNote(stringResource(R.string.currency_note))
        Spacer(Modifier.height(14.dp))
        PButton(stringResource(R.string.done), Modifier.fillMaxWidth(), main = true, onClick = onDismiss)
    }
}

@Composable
private fun UnitRow(name: String, sub: String, on: Boolean, onClick: () -> Unit) {
    val p = P.c
    Row(
        Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(on, null, colors = RadioButtonDefaults.colors(selectedColor = p.active, unselectedColor = p.dim))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(name, size = 15)
            Txt(sub, size = 12, color = p.muted)
        }
    }
}

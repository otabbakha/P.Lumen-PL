package app.plumen.ui.screens

import androidx.annotation.StringRes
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.api.Brands
import app.plumen.data.Currency
import app.plumen.data.DistanceUnit
import app.plumen.data.Units
import app.plumen.data.unitsFor
import app.plumen.data.withCurrency
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.SectionLabel
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.ListRow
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

/** Distance and currency under Settings › Display and units. */
@Composable
internal fun UnitsChoice(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var currency by remember { mutableStateOf(false) }
    Card(padding = 10.dp) {
        Choice(stringResource(R.string.distance)) {
            Segmented(DistanceUnit.entries.map { it to stringResource(distanceName(it)) }, s.distanceUnit) { vm.setDistance(it) }
            SheetNote(stringResource(R.string.units_shown_as, s.distanceUnit.short, s.distanceUnit.speed, s.distanceUnit.useLong) + " " + stringResource(R.string.units_saved_km))
        }
        Divider()
        ListRow(null, stringResource(R.string.currency), sub = s.currency.symbol + " " + stringResource(currencyName(s.currency))) { currency = true }
    }
    if (currency) Sheet(stringResource(R.string.currency), { currency = false }) {
        SheetCard(Modifier.selectableGroup()) {
            Currency.entries.forEach { c -> row { UnitRow(c.symbol + " " + stringResource(currencyName(c)), perKwh(c), c == s.currency) { vm.setCurrency(c) } } }
        }
        SheetNote(stringResource(R.string.currency_note))
    }
}

/** During the setup the units come with the country of the account, until the user chooses. */
@Composable
internal fun UnitsFollowCountry(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val country = Brands.byId(s.brandId).countryOrDefault(s.country)
    LaunchedEffect(country, s.unitsChosen) {
        if (s.unitsChosen) return@LaunchedEffect
        val (d, c) = unitsFor(country)
        if (s.distanceUnit != d || s.currency != c) vm.update { it.withCurrency(c).copy(distanceUnit = d) }
    }
}

/** Both choices as lists, so that more units can join them. */
@Composable
internal fun UnitsSheet(vm: MainViewModel, onDismiss: () -> Unit) {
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

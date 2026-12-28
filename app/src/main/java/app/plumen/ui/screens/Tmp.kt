package app.plumen.ui.screens

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.domain.*
import app.plumen.tmpPage
import app.plumen.ui.*
import app.plumen.ui.Card

@Composable internal fun TmpAutoMask(modifier: Modifier, page: @Composable () -> Unit) {
    val p = P.c
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = false).padding(horizontal = 8.dp)) { page() }
        Box(Modifier.matchParentSize().background((if (p.dark) Color(0xFF2A2D31) else Color(0xFFB9BDC2)).copy(alpha = 0.78f)).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
        Box(Modifier.matchParentSize().padding(horizontal = 12.dp).padding(top = 12.dp, bottom = BottomBarHeight + 28.dp), contentAlignment = Alignment.Center) {
            Card(Modifier.verticalScroll(rememberScrollState()), padding = 18.dp, borderColor = p.active) {
                Icon(Ic.car, null, tint = p.active, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(10.dp))
                Txt(tx("Use P.Lumen in your car", "P.Lumen im Auto nutzen"), size = 19, weight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Txt(tx("Android Auto only shows apps like P.Lumen when they come from Google Play. Your version is from GitHub. Become a tester, then you see your trip and charging stops in the car too (test version).", "Android Auto zeigt Apps wie P.Lumen nur, wenn sie aus Google Play kommen. Deine Version ist von GitHub. Werde Tester, dann siehst du deine Reise und Ladestopps auch im Auto (Testversion)."), size = 14, color = p.muted)
                Spacer(Modifier.height(16.dp))
                PButton(tx("Become a tester", "Tester werden"), Modifier.fillMaxWidth(), main = true) {}
            }
        }
    }
}

@Composable internal fun TmpInviteCard() {
    val p = P.c
    var gone by remember { mutableStateOf(false) }
    if (!gone) Dismissible("invite", true, { gone = true }) { close ->
        Card(Modifier.padding(top = 16.dp), padding = 14.dp) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Ic.car, null, tint = p.active, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Txt(tx("Help test P.Lumen in Google Play", "Hilf mit beim Test in Google Play"), size = 15, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Txt(tx("As a tester you can use P.Lumen in Android Auto too.", "Als Tester kannst du P.Lumen auch in Android Auto nutzen."), size = 13, color = p.muted)
                }
                Spacer(Modifier.width(14.dp))
                CloseButton(close)
            }
            Spacer(Modifier.height(12.dp))
            val a = tx("Later", "Später"); val b = tx("Find out more", "Mehr dazu")
            ButtonPair(listOf(a, b), compact = true) { m -> PButton(a, m, compact = true, onClick = close); PButton(b, m, compact = true, main = true) {} }
        }
    }
}

@Composable internal fun tmpNote() = tx("P.Lumen 9.9.9 is available", "P.Lumen 9.9.9 ist verfügbar", "P.Lumen 9.9.9 est disponible", "A P.Lumen 9.9.9 está disponível") to tx("Tap to open Google Play.", "Tippe, um Google Play zu öffnen.", "Touchez pour ouvrir Google Play.", "Toca para abrir o Google Play.")

@Composable internal fun TmpUpdateCard() {
    val p = P.c
    var gone by remember { mutableStateOf(false) }
    if (!gone) Dismissible("update", true, { gone = true }) { close ->
        Card(Modifier.padding(top = 16.dp).border(1.5.dp, p.gold, RoundedCornerShape(18.dp)), padding = 16.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(tx("Update available", "Update verfügbar", "Mise à jour disponible", "Atualização disponível").uppercase(), size = 11, color = p.gold, weight = FontWeight.SemiBold, letter = 1f, modifier = Modifier.weight(1f))
                CloseButton(close)
            }
            Spacer(Modifier.height(6.dp))
            Txt(androidx.compose.ui.res.stringResource(R.string.version_n, "9.9.9"), size = 20, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            PButton(tx("Open Google Play", "Google Play öffnen", "Ouvrir Google Play", "Abrir o Google Play"), Modifier.fillMaxWidth(), main = true) {}
        }
    }
}

@Composable private fun Step(n: Int, title: String, text: String, buttons: (@Composable () -> Unit)? = null) = Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
    val p = P.c
    Box(Modifier.size(26.dp).border(1.5.dp, p.active, CircleShape), contentAlignment = Alignment.Center) { Txt("$n", size = 13, weight = FontWeight.SemiBold, color = p.active) }
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
        Txt(title, size = 15, weight = FontWeight.SemiBold)
        Txt(text, size = 13, color = p.muted)
        if (buttons != null) { Spacer(Modifier.height(10.dp)); buttons() }
    }
}

@Composable internal fun TmpTesterSheet(onDismiss: () -> Unit) = Sheet(tx("Become a tester in Google Play", "Tester bei Google Play werden"), onDismiss) {
    val p = P.c
    SheetCard {
        row { Step(1, tx("Save a backup", "Sicherung speichern"), tx("Your trips, charges and settings, just in case.", "Deine Fahrten, Ladungen und Einstellungen, für alle Fälle.")) { PButton(tx("Save backup", "Sicherung speichern"), Modifier.fillMaxWidth(), compact = true) {} } }
        row { Step(2, tx("Sign up as a tester", "Als Tester anmelden"), tx("First join the group, then sign up. Use the Google account of your Play Store for both.", "Tritt erst der Gruppe bei, dann melde dich an. Nimm für beides das Google-Konto aus deinem Play Store.")) {
            val a = tx("Join the group", "Gruppe beitreten"); val b = tx("Sign up", "Anmelden")
            ButtonPair(listOf(a, b), compact = true) { m -> PButton(a, m, compact = true) {}; PButton(b, m, compact = true) {} }
        } }
        row { Step(3, tx("Update P.Lumen", "P.Lumen aktualisieren"), tx("Open P.Lumen in Google Play and tap \u201CUpdate\u201D.", "Öffne P.Lumen in Google Play und tippe auf \u201EAktualisieren\u201C.")) }
    }
    Spacer(Modifier.height(12.dp))
    Card(padding = 14.dp, background = p.active.copy(alpha = 0.10f), borderColor = p.active) {
        Row {
            Icon(Ic.alert, null, tint = p.active, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Txt(tx("Please don't uninstall P.Lumen. Otherwise you have to sign in again and set up remote control again.", "P.Lumen bitte nicht deinstallieren, sonst musst du dich neu anmelden und die Fernsteuerung neu einrichten."), size = 14)
        }
    }
}

internal fun tmpNews(ctx: Context) = NewsStore(ctx).all.filter { it.id in listOf(24, 23, 22, 20) }.map { if (it.id == 22) it.copy(title = mapOf("en" to "Only strong stations in the list", "de" to "Nur starke Ladestationen zeigen"), text = mapOf("en" to "Tap \u201C100 kW+\u201D and slow stations are gone.", "de" to "Tippe auf \u201EAb 100 kW\u201C, dann sind langsame weg.")) else it }

@Composable internal fun TmpNewsPicture(id: Int, language: String) {
    val p = P.c; val ctx = LocalContext.current
    val b = remember(id) { android.graphics.BitmapFactory.decodeFile(java.io.File(ctx.filesDir, "n_${id}_${if (p.dark) "dunkel" else "hell"}_${if (language == "de") "de" else "en"}.webp").path) } ?: return
    val shape = RoundedCornerShape(18.dp)
    Image(b.asImageBitmap(), null, Modifier.padding(top = 6.dp, bottom = 10.dp).fillMaxWidth().heightIn(max = 180.dp).clip(shape).border(1.dp, p.border, shape), contentScale = ContentScale.FillWidth, alignment = Alignment.TopCenter)
}

@Composable internal fun TmpTips(page: String) {
    val p = P.c
    Spacer(Modifier.height(14.dp))
    SectionLabel(tx("What changes your range", "Was deine Reichweite ändert"))
    if (page == "tips_few") Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
        Txt(tx("P.Lumen is still collecting trips for a fair comparison.", "P.Lumen sammelt noch Fahrten für einen fairen Vergleich."), size = 13, color = p.muted)
    } else Card(padding = 8.dp) {
        fun less(km: Int, en: Boolean) = "≈ $km km " + if (en) "less" else "weniger"
        val en = tx("e", "d") == "e"
        ListRow(Ic.snowflake, tx("Cold", "Kälte"), sub = "0–10 °C", value = less(40, en), valueColor = p.text) {}
        Divider()
        ListRow(Ic.gauge, tx("Fast trips", "Schnelle Fahrten"), sub = tx("Average over 80 km/h", "Im Schnitt über 80 km/h"), value = less(35, en), valueColor = p.text) {}
        Divider()
        ListRow(Ic.route, tx("Short trips", "Kurze Fahrten"), sub = tx("Under 8 km", "Unter 8 km"), value = less(30, en), valueColor = p.text) {}
        Spacer(Modifier.height(4.dp))
        Txt(tx("Per full charge, compared with your other trips.", "Je voller Ladung, verglichen mit deinen anderen Fahrten."), size = 11, color = p.dim)
    }
    if (page == "tips_sheet") Sheet(tx("Cold", "Kälte"), {}, icon = Ic.snowflake) {
        Txt(tx("≈ 40 km less per full charge", "≈ 40 km weniger je voller Ladung"), size = 18, weight = FontWeight.SemiBold)
        Txt(tx("At 0–10 °C, compared with 10–20 °C", "Bei 0–10 °C, verglichen mit 10–20 °C"), size = 13, color = p.muted)
        Spacer(Modifier.height(14.dp))
        SheetCard {
            row { Column(Modifier.padding(vertical = 12.dp)) {
                Txt(tx("What you can do", "Was du tun kannst"), size = 14, weight = FontWeight.SemiBold)
                Txt(tx("Heat the car while it is still plugged in. Then less comes out of the battery.", "Heize vor, solange das Auto noch am Kabel hängt. Dann kommt weniger aus dem Akku."), size = 14, color = p.muted)
            } }
            row { Column(Modifier.padding(vertical = 12.dp)) {
                Txt(tx("How P.Lumen knows", "Woher P.Lumen das weiß"), size = 14, weight = FontWeight.SemiBold)
                Txt(tx("From 33 of your trips, compared with similar ones. Wind, hills and heating can play a part too.", "Aus 33 deiner Fahrten, verglichen mit ähnlichen. Auch Wind, Berge und Heizung können mitspielen."), size = 14, color = p.muted)
            } }
        }
    }
}

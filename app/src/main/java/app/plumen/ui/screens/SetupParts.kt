package app.plumen.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import app.plumen.R
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.Txt
import app.plumen.ui.rememberAnimationsOff
import kotlinx.coroutines.delay

/** How many dashes stand at the top; "Your car" with its up to three pages is one of them. */
internal const val SETUP_STEPS = 6

/** One page of the setup: dashes up to the [group]th step, "Skip", [title], the content and what stays at the bottom. */
@Composable
internal fun SetupPage(
    group: Int, title: String?, lead: String? = null, above: String? = null, onSkip: (() -> Unit)? = null,
    footer: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    val p = P.c
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(SETUP_STEPS) { i ->
                    Box(Modifier.width(18.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i < group) p.active else p.border))
                }
            }
            if (onSkip != null) Box(
                Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onSkip).padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Txt(stringResource(R.string.st_skip), size = 14, color = p.muted) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(10.dp))
            if (above != null) { Txt(above, size = 13, color = p.active, weight = FontWeight.Medium); Spacer(Modifier.height(2.dp)) }
            if (title != null) Txt(title, size = 26, weight = FontWeight.SemiBold)
            if (lead != null) { Spacer(Modifier.height(6.dp)); Txt(lead, size = 15, color = p.muted) }
            if (title != null) Spacer(Modifier.height(14.dp))
            content()
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, content = footer)
    }
}

/** "What happens here" and "Why", on every page. */
@Composable
internal fun Explain(what: AnnotatedString, why: String) {
    val p = P.c
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(p.card).border(1.dp, p.border, shape).padding(14.dp)) {
        ExplainHead(stringResource(R.string.st_what))
        Text(what, color = p.text, fontSize = 14.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(10.dp))
        ExplainHead(stringResource(R.string.st_why))
        Text(why, color = p.text, fontSize = 14.sp, lineHeight = 21.sp)
    }
}

@Composable
internal fun Explain(what: String, why: String) = Explain(AnnotatedString(what), why)

@Composable
private fun ExplainHead(text: String) =
    Txt(text.uppercase(), size = 12, color = P.c.muted, weight = FontWeight.SemiBold, letter = 0.6f, modifier = Modifier.padding(bottom = 2.dp))

/** A quiet choice under the main button. */
@Composable
internal fun LinkText(text: String, modifier: Modifier = Modifier, color: Color = P.c.muted, onClick: () -> Unit) = Box(
    modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
    contentAlignment = Alignment.Center,
) { Text(text, color = color, fontSize = 14.sp, textDecoration = TextDecoration.Underline, textAlign = TextAlign.Center) }

/** [template] with its %1$s in bold. */
internal fun boldIn(template: String, value: String): AnnotatedString = buildAnnotatedString {
    append(template.substringBefore("%1\$s"))
    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold)); append(value); pop()
    append(template.substringAfter("%1\$s", ""))
}

/** Selectable row: title and a line below; the border shows the choice. */
@Composable
internal fun OptionRow(title: String, sub: String?, selected: Boolean, onClick: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).border(1.5.dp, if (selected) p.active else p.border, shape)
            .clickable(role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected }
            .heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp).border(1.5.dp, if (selected) p.active else p.dim, CircleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(p.active))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 15)
            if (sub != null) Txt(sub, size = 12, color = p.muted)
        }
    }
}

// ---------------- popups ----------------

/** A short explanation at the right moment: a small picture, a sentence and one button; a tap beside it closes it too. */
@Composable
internal fun SetupPopup(
    title: String, text: String?, button: String, onButton: () -> Unit, onDismiss: () -> Unit = onButton,
    second: String? = null, bare: Boolean = false, picture: @Composable BoxScope.() -> Unit,
) = Dialog(onDismiss) { PopupCard(title, text, button, onButton, second, onDismiss, bare, picture) }

/** [bare]: the picture stands without the box around it. */
@Composable
internal fun PopupCard(title: String, text: String?, button: String, onButton: () -> Unit, second: String?, onSecond: () -> Unit, bare: Boolean, picture: @Composable BoxScope.() -> Unit) {
    val p = P.c
    val still = rememberAnimationsOff()
    val pop = remember { Animatable(if (still) 1f else 0.86f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 420f)) }
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = ((pop.value - 0.86f) / 0.1f).coerceIn(0f, 1f) }
            .fillMaxWidth().clip(shape).background(p.card).border(1.dp, p.border, shape).verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Box(
            if (bare) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().heightIn(min = 130.dp).clip(RoundedCornerShape(16.dp)).background(p.surface).padding(12.dp),
            contentAlignment = Alignment.Center, content = picture,
        )
        Spacer(Modifier.height(14.dp))
        Txt(title, size = 18, weight = FontWeight.SemiBold)
        if (text != null) { Spacer(Modifier.height(6.dp)); Text(text, color = p.muted, fontSize = 14.sp, lineHeight = 21.sp) }
        Spacer(Modifier.height(16.dp))
        PButton(button, Modifier.fillMaxWidth(), main = true, onClick = onButton)
        if (second != null) LinkText(second, Modifier.align(Alignment.CenterHorizontally), onClick = onSecond)
    }
}

/** Seconds that run from 0 to [length] again and again; still at [rest] without animations. */
@Composable
internal fun rememberLoop(length: Float, rest: Float): () -> Float {
    if (rememberAnimationsOff()) return { rest }
    val t = rememberInfiniteTransition(label = "loop").animateFloat(0f, length, infiniteRepeatable(tween((length * 1000).toInt(), easing = LinearEasing), RepeatMode.Restart), label = "t")
    return { t.value }
}

/** A round fingertip that presses once in every loop. */
@Composable
internal fun Finger(modifier: Modifier = Modifier) {
    val t = rememberLoop(1.8f, 0.9f)
    val white = Color.White
    Box(
        modifier.size(26.dp).graphicsLayer {
            // Comes closer, presses, and leaves again.
            val press = 1f - kotlin.math.abs(t() - 0.9f) / 0.9f
            val s = 1.25f - 0.35f * press
            scaleX = s; scaleY = s; alpha = 0.45f + 0.45f * press
        }.clip(CircleShape).background(white.copy(alpha = 0.75f)).border(2.dp, white, CircleShape),
    )
}

/** What Android may ask after the sign-in, with a finger on the right answer. */
@Composable
internal fun BoxScope.OpenWithPicture() {
    val p = P.c
    Column(Modifier.width(200.dp).clip(RoundedCornerShape(14.dp)).background(p.card).padding(14.dp)) {
        Txt(stringResource(R.string.st_open_with), size = 12, color = p.muted)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(p.surface), contentAlignment = Alignment.Center) {
                Icon(androidx.compose.ui.res.painterResource(R.drawable.logo_mark), null, tint = p.gold, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Txt("P.Lumen", size = 14, weight = FontWeight.Medium)
            Finger(Modifier.offset(x = 10.dp, y = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(p.surface))
            Spacer(Modifier.width(12.dp))
            Txt(stringResource(R.string.st_brand_app), size = 14, color = p.muted)
        }
    }
}

/** A message that slides onto a phone. */
@Composable
internal fun BoxScope.SmsPicture() {
    val p = P.c
    val t = rememberLoop(3f, 1.5f)
    Box(Modifier.size(150.dp, 112.dp)) {
        Box(Modifier.align(Alignment.CenterEnd).size(66.dp, 108.dp).border(2.dp, p.muted, RoundedCornerShape(12.dp)))
        Box(
            Modifier.align(Alignment.CenterStart).offset(x = 18.dp).graphicsLayer {
                val inside = (t() / 0.5f).coerceIn(0f, 1f) * ((3f - t()) / 0.4f).coerceIn(0f, 1f)
                alpha = inside; translationX = (inside - 1f) * 26.dp.toPx()
            }.clip(RoundedCornerShape(10.dp, 10.dp, 10.dp, 2.dp)).background(p.active).padding(horizontal = 10.dp, vertical = 6.dp),
        ) { Txt(stringResource(R.string.st_pop_sms_bubble), size = 12, color = if (p.dark) p.background else Color.White, weight = FontWeight.SemiBold, maxLines = 1) }
    }
}

/** The two side by side, so that nobody takes one for the other. */
@Composable
internal fun BoxScope.PasswordAndPin() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SecretTile(Ic.lock, stringResource(R.string.st_password), "abc123…", stringResource(R.string.st_password_is), false, Modifier.weight(1f))
        SecretTile(Ic.fingerprint, stringResource(R.string.st_pin), "• • • •", stringResource(R.string.st_pin_is), true, Modifier.weight(1f))
    }
}

@Composable
private fun SecretTile(icon: ImageVector, title: String, sample: String, text: String, strong: Boolean, modifier: Modifier) {
    val p = P.c
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.clip(shape).background(p.surface).border(1.5.dp, if (strong) p.active else p.border, shape).padding(12.dp)) {
        Icon(icon, null, tint = if (strong) p.active else p.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(6.dp))
        Txt(title, size = 15, weight = FontWeight.SemiBold)
        Txt(sample, size = 14, color = if (strong) p.active else p.muted)
        Spacer(Modifier.height(4.dp))
        Txt(text, size = 12, color = p.muted)
    }
}

@Composable
internal fun BoxScope.BellPicture() {
    val t = rememberLoop(2.4f, 0f)
    Icon(
        Ic.bell, null, tint = P.c.active,
        modifier = Modifier.size(48.dp).graphicsLayer {
            val at = t()
            rotationZ = if (at < 1f) kotlin.math.sin(at * 6 * Math.PI).toFloat() * 14f * (1f - at) else 0f
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.1f)
        },
    )
}

/**
 * Asked once, a moment after the car is first seen: may the app send notifications? Only then does Android ask.
 * [onAsked]: answered, or there is nothing to ask for.
 */
@Composable
internal fun NotesQuestion(onAsked: () -> Unit) {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) onAsked()
        else { delay(1200); open = true }
    }
    if (open) SetupPopup(
        stringResource(R.string.st_pop_notes), stringResource(R.string.st_pop_notes_text), stringResource(R.string.st_notes_yes),
        { onAsked(); if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }, onDismiss = onAsked, second = stringResource(R.string.st_notes_no),
    ) { BellPicture() }
}

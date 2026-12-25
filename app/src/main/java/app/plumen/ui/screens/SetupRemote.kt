package app.plumen.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.R
import app.plumen.remote.RemoteBlock
import app.plumen.ui.Card
import app.plumen.ui.Divider
import app.plumen.ui.DotSpinner
import app.plumen.ui.Field
import app.plumen.ui.Ic
import app.plumen.ui.MainViewModel
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.RemoteInfo
import app.plumen.ui.SetupPhase
import app.plumen.ui.SetupUi
import app.plumen.ui.SmsUi
import app.plumen.ui.Txt
import kotlinx.coroutines.delay

/** START: nothing asked yet. ASK: "Do you know your PIN?" NO: how to get one. CODE, PIN: what is typed in. */
internal enum class Remote { START, ASK, NO, CODE, PIN }

@Composable
internal fun RemoteStep(vm: MainViewModel, onNext: () -> Unit) {
    val remote by vm.remote.collectAsStateWithLifecycle()
    val request by vm.sms.collectAsStateWithLifecycle()
    val setup by vm.setup.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.updateRemoteInfo() }
    DisposableEffect(Unit) { onDispose { vm.leaveSetup() } }
    LaunchedEffect(setup.phase) { if (setup.phase == SetupPhase.WORKS) { delay(1500); onNext() } }
    RemotePage(remote, request, setup, vm::requestSms, vm::activateRemote, vm::checkRemoteAgain, vm::leaveSetup, onNext)
}

/** Back on the page: where the SMS that is on its way or has come is waited for, so none is asked for twice. */
internal fun remoteStart(request: SmsUi): Remote = if (request.busy || request.okAt != null) Remote.CODE else Remote.START

/** A second SMS makes the code of the first one invalid: not while one is on its way, and not within the pause ([wait] seconds left). */
internal fun maySend(request: SmsUi, wait: Int): Boolean = !request.busy && wait <= 0

/**
 * Remote control: an SMS code, then the PIN. The SMS is only sent after "Yes" to the question whether the PIN
 * is known, as there are few codes a day. Code and PIN stay in memory only, never in the saved state.
 */
@Composable
internal fun RemotePage(
    remote: RemoteInfo, request: SmsUi, setup: SetupUi, onSms: () -> Unit, onActivate: (code: String, pin: String, accepted: () -> Unit) -> Unit,
    onCheck: () -> Unit, onReset: () -> Unit, onNext: () -> Unit, start: Remote = remoteStart(request),
) {
    val p = P.c
    var at by remember { mutableStateOf(start) }
    var code by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var popup by remember { mutableStateOf(0) }
    var explained by rememberSaveable { mutableStateOf(false) }
    var difference by remember { mutableStateOf(false) }
    val works = setup.phase == SetupPhase.WORKS
    val ready = remote.block == RemoteBlock.NONE && setup.phase == SetupPhase.IDLE
    val noCodes = remote.codesToday >= CODES_PER_DAY && !setup.busy && !works
    val wait = smsWait(request.okAt)
    fun send() { at = Remote.CODE; if (maySend(request, wait)) onSms() }
    fun yes() { if (explained) send() else { explained = true; popup = 1 } }

    SetupPage(
        5, stringResource(R.string.setup_sum_remote), stringResource(R.string.st_rc_lead), onSkip = onNext,
        footer = {
            when {
                ready -> PButton(stringResource(R.string.st_next), Modifier.fillMaxWidth(), main = true, onClick = onNext)
                at == Remote.START && !noCodes -> PButton(stringResource(R.string.st_rc_go), Modifier.fillMaxWidth(), main = true) { at = Remote.ASK }
                at == Remote.CODE && request.okAt != null -> PButton(stringResource(R.string.st_next), Modifier.fillMaxWidth(), main = true, enabled = code.length >= 4) { at = Remote.PIN }
                at == Remote.PIN && !works -> PButton(stringResource(R.string.activate), Modifier.fillMaxWidth(), main = true, enabled = pin.length == 4 && !noCodes, busy = setup.busy) {
                    onActivate(code, pin) { code = ""; pin = "" }
                }
            }
            if (!ready && !works && at != Remote.NO) LinkText(stringResource(R.string.st_later), onClick = onNext)
        },
    ) {
        if (!ready) { ServicesFirst(); Spacer(Modifier.height(14.dp)) }
        if (!ready) Card(padding = 14.dp) {
            Need(1, stringResource(R.string.st_rc_sms), stringResource(R.string.st_rc_sms_sub), done = at == Remote.PIN)
            Spacer(Modifier.height(10.dp)); Divider(); Spacer(Modifier.height(10.dp))
            Need(2, stringResource(R.string.st_rc_pin), stringResource(R.string.st_rc_pin_sub), done = works)
            LinkText(stringResource(R.string.st_rc_difference), Modifier.padding(start = 26.dp), p.active) { difference = true }
        }
        when {
            ready -> ResultLine(true, stringResource(R.string.st_rc_ready))
            noCodes -> ResultLine(false, stringResource(R.string.setup_no_codes))
            at == Remote.ASK -> Question(stringResource(R.string.st_rc_ask), stringResource(R.string.st_rc_ask_sub), stringResource(R.string.st_no), { at = Remote.NO }, stringResource(R.string.st_yes), ::yes)
            at == Remote.NO -> Question(stringResource(R.string.st_rc_no), stringResource(R.string.st_rc_no_text), stringResource(R.string.st_later), onNext, stringResource(R.string.st_rc_have), ::yes)
            at == Remote.CODE -> {
                Spacer(Modifier.height(14.dp))
                when {
                    request.okAt != null -> {
                        Txt(stringResource(R.string.st_rc_sent), size = 14, color = p.muted, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        // Letters are allowed, and it has no fixed length.
                        Field(code, { v -> code = v.filterNot { it.isWhitespace() } }, stringResource(R.string.st_rc_code))
                    }
                    request.busy -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        DotSpinner(20.dp, p.gold); Spacer(Modifier.width(10.dp)); Txt(stringResource(R.string.st_rc_sending), size = 14, color = p.muted)
                    }
                    else -> request.error?.let { ResultLine(false, stringResource(R.string.sms_failed, stringResource(it, request.brand))) }
                }
                Resend(request.okAt, request.busy) { onSms() }
            }
            at == Remote.PIN -> {
                Spacer(Modifier.height(14.dp))
                if (!works) {
                    Txt(stringResource(R.string.st_rc_enter_pin), size = 14, color = p.muted, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    PinField(pin, enabled = !setup.busy) { pin = it }
                }
                SetupResult(setup, if (remote.canCheck) ({ onCheck() }) else null)
                if (setup.phase == SetupPhase.FAILED) LinkText(stringResource(R.string.try_again), Modifier.align(Alignment.CenterHorizontally)) { code = ""; pin = ""; onReset(); at = Remote.CODE }
            }
        }
        Spacer(Modifier.height(16.dp))
        val what = stringResource(R.string.st_rc_what)
        val help = listOf(R.string.st_rc_nopin to R.string.st_rc_nopin_text, R.string.st_rc_forgot to R.string.st_rc_forgot_text).map { (a, b) -> stringResource(a) to stringResource(b) }
        Explain(
            buildAnnotatedString {
                append(what)
                // Not needed any more once the PIN is known.
                if (!ready && (at == Remote.START || at == Remote.ASK)) help.forEach { (head, text) ->
                    append("\n\n"); pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold)); append(head); pop(); append(" $text")
                }
            },
            stringResource(R.string.st_rc_why),
        )
    }

    if (popup == 1) SetupPopup(stringResource(R.string.st_pop_sms), stringResource(R.string.st_pop_sms_1), stringResource(R.string.st_next), { popup = 2 }, onDismiss = { popup = 0; explained = false }) { SmsPicture() }
    if (popup == 2) SetupPopup(stringResource(R.string.st_pop_sms), stringResource(R.string.st_pop_sms_2), stringResource(R.string.st_pop_sms_ok), { popup = 0; send() }, onDismiss = { popup = 0; explained = false }, bare = true) { PasswordAndPin() }
    if (difference) SetupPopup(stringResource(R.string.st_pop_pin), stringResource(R.string.st_pop_pin_text), stringResource(R.string.st_got_it), { difference = false }, bare = true) { PasswordAndPin() }
}

/** Without the connected services of the car no command arrives, however well the rest is set up. */
@Composable
internal fun ServicesFirst() {
    val p = P.c
    Row {
        Icon(Ic.info, null, tint = p.muted, modifier = Modifier.padding(top = 1.dp).size(17.dp))
        Spacer(Modifier.width(8.dp))
        Txt(stringResource(R.string.services_first), size = 13, color = p.muted, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Need(number: Int, title: String, sub: String, done: Boolean) {
    val p = P.c
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).border(1.5.dp, if (done) p.green else p.active, CircleShape), contentAlignment = Alignment.Center) {
            if (done) Icon(Ic.check, null, tint = p.green, modifier = Modifier.size(14.dp)) else Txt(number.toString(), size = 13, color = p.active, weight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 15)
            Txt(sub, size = 13, color = p.muted)
        }
    }
}

@Composable
private fun Question(title: String, text: String, no: String, onNo: () -> Unit, yes: String, onYes: () -> Unit) {
    val p = P.c
    val shape = RoundedCornerShape(16.dp)
    Spacer(Modifier.height(12.dp))
    Column(Modifier.fillMaxWidth().clip(shape).background(p.card).border(1.5.dp, p.active, shape).padding(14.dp)) {
        Txt(title, size = 15, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Txt(text, size = 14, color = p.muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(no, Modifier.weight(1f), onClick = onNo)
            PButton(yes, Modifier.weight(1f), main = true, onClick = onYes)
        }
    }
}

/** Another SMS, but only after the pause: a second code makes the first one invalid. */
@Composable
private fun Resend(okAt: Long?, busy: Boolean, onClick: () -> Unit) {
    if (busy) return
    val wait = smsWait(okAt)
    Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
        if (wait > 0) Txt(stringResource(R.string.st_rc_resend_in, minutes(wait)), size = 13, color = P.c.muted, align = TextAlign.Center, modifier = Modifier.padding(vertical = 12.dp))
        else LinkText(stringResource(R.string.st_rc_resend), onClick = onClick)
    }
}

/** Four boxes for the PIN; what is typed shows as dots. */
@Composable
private fun PinField(value: String, enabled: Boolean, onChange: (String) -> Unit) {
    val p = P.c
    val label = stringResource(R.string.st_rc_enter_pin)
    BasicTextField(
        value, { v -> onChange(v.filter { it.isDigit() }.take(4)) }, enabled = enabled, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        decorationBox = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                repeat(4) { i ->
                    val shape = RoundedCornerShape(12.dp)
                    Box(Modifier.size(48.dp, 52.dp).clip(shape).background(p.surface).border(1.5.dp, if (i <= value.length) p.active else p.border, shape), contentAlignment = Alignment.Center) {
                        if (i < value.length) Box(Modifier.size(10.dp).clip(CircleShape).background(p.text))
                    }
                }
            }
        },
    )
}

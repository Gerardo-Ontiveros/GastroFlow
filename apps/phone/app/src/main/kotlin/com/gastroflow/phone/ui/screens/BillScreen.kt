package com.gastroflow.phone.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gastroflow.phone.R
import com.gastroflow.phone.data.protocol.Bill
import com.gastroflow.phone.data.protocol.PaymentMethod
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.domain.MAX_TIP_PERCENT
import com.gastroflow.phone.domain.SPLIT_RANGE
import com.gastroflow.phone.domain.TIP_OPTIONS
import com.gastroflow.phone.domain.formatPesos
import com.gastroflow.phone.domain.parseTipPercent
import com.gastroflow.phone.ui.BillUi
import com.gastroflow.phone.ui.components.DottedDivider
import com.gastroflow.phone.ui.components.EmptyState
import com.gastroflow.phone.ui.components.GastroTextField
import com.gastroflow.phone.ui.components.PrimaryButton
import com.gastroflow.phone.ui.components.RoundIconButton
import com.gastroflow.phone.ui.components.ScreenHeader
import com.gastroflow.phone.ui.components.SecondaryButton
import com.gastroflow.phone.ui.components.TicketCard
import com.gastroflow.phone.ui.components.grain
import com.gastroflow.phone.ui.formatDateTime
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing

@Composable
fun BillScreen(
    ui: BillUi?,
    connection: ConnectionState,
    pending: Int,
    onBack: () -> Unit,
    onTip: (Int, Boolean) -> Unit,
    onCustomTip: () -> Unit,
    onSplit: (Int) -> Unit,
    onMethod: (PaymentMethod) -> Unit,
    onPay: () -> Unit,
    onDone: () -> Unit,
) {
    if (ui == null) return
    Column(Modifier.fillMaxSize().background(Gastro.colors.background).grain().imePadding()) {
        ScreenHeader(
            title = if (ui.paid != null) "Cuenta pagada" else "Cuenta",
            eyebrow = "Mesa ${ui.table}",
            connection = connection,
            pending = pending,
            onBack = if (ui.paid != null) null else onBack,
        )
        AnimatedContent(
            targetState = ui.paid != null,
            transitionSpec = { fadeIn(Motion.screen()) togetherWith fadeOut(Motion.state()) },
            label = "paid",
            modifier = Modifier.weight(1f),
        ) { paid ->
            when {
                paid -> PaidConfirmation(ui.paid!!, onDone)
                ui.nothingToCharge -> EmptyState(
                    icon = R.drawable.ic_receipt_long,
                    title = "Nada que cobrar",
                    body = "Esta mesa no tiene pedidos abiertos. Toma la orden primero.",
                )
                else -> BillEditor(ui, onTip, onCustomTip, onSplit, onMethod, onPay)
            }
        }
    }
}

@Composable
private fun BillEditor(
    ui: BillUi,
    onTip: (Int, Boolean) -> Unit,
    onCustomTip: () -> Unit,
    onSplit: (Int) -> Unit,
    onMethod: (PaymentMethod) -> Unit,
    onPay: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            AnimatedVisibility(ui.error != null, enter = expandVertically(Motion.state()) + fadeIn(Motion.state()), exit = shrinkVertically(Motion.state()) + fadeOut(Motion.micro())) {
                ErrorCard(ui.error.orEmpty())
            }
            val bill = ui.bill
            if (bill == null) {
                Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Palette.achiote, strokeWidth = 2.dp)
                }
            } else {
                PrintedTicket(bill, recalculating = ui.loading)
            }

            Text("PROPINA", style = GastroType.labelCaps, color = Gastro.colors.textMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                TIP_OPTIONS.forEach { pct ->
                    SecondaryButton(
                        "$pct %",
                        onClick = { onTip(pct, false) },
                        selected = !ui.customTip && ui.tipPercent == pct,
                        compact = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                SecondaryButton("Otra", onClick = onCustomTip, selected = ui.customTip, compact = true, modifier = Modifier.weight(1.1f))
            }
            if (ui.customTip) CustomTip(ui.tipPercent, onTip)

            Text("DIVIDIR ENTRE", style = GastroType.labelCaps, color = Gastro.colors.textMuted)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                RoundIconButton(R.drawable.ic_remove, "Una persona menos", { onSplit(ui.splitBetween - 1) }, enabled = ui.splitBetween > SPLIT_RANGE.first)
                Text(
                    "${ui.splitBetween}",
                    style = GastroType.monoDisplay,
                    color = Gastro.colors.text,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(Spacing.xxxl),
                )
                RoundIconButton(R.drawable.ic_add, "Una persona más", { onSplit(ui.splitBetween + 1) }, enabled = ui.splitBetween < SPLIT_RANGE.last, filled = true)
                Text(
                    if (ui.splitBetween == 1) "Paga una persona" else "personas",
                    style = GastroType.body,
                    color = Gastro.colors.textMuted,
                )
            }

            Text("FORMA DE PAGO", style = GastroType.labelCaps, color = Gastro.colors.textMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), modifier = Modifier.padding(bottom = Spacing.l)) {
                SecondaryButton("Tarjeta", { onMethod(PaymentMethod.CARD) }, Modifier.weight(1f), R.drawable.ic_credit_card, selected = ui.method == PaymentMethod.CARD)
                SecondaryButton("Efectivo", { onMethod(PaymentMethod.CASH) }, Modifier.weight(1f), R.drawable.ic_payments, selected = ui.method == PaymentMethod.CASH)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .background(Gastro.colors.surface)
                .border(Spacing.hairline, Gastro.colors.hairline)
                .navigationBarsPadding()
                .padding(Spacing.l),
        ) {
            PrimaryButton(
                text = if (ui.method == PaymentMethod.CARD) "Cobrar con tarjeta" else "Cobrar en efectivo",
                icon = if (ui.method == PaymentMethod.CARD) R.drawable.ic_credit_card else R.drawable.ic_payments,
                trailing = ui.bill?.let { formatPesos(it.total) },
                onClick = onPay,
                loading = ui.paying,
                enabled = ui.bill != null && !ui.loading,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CustomTip(current: Int, onTip: (Int, Boolean) -> Unit) {
    var text by rememberSaveable { mutableStateOf(current.toString()) }
    val valid = parseTipPercent(text)
    GastroTextField(
        value = text,
        onValueChange = { value ->
            text = value.filter { it.isDigit() }.take(2)
            parseTipPercent(text)?.let { onTip(it, true) }
        },
        label = "Propina en %",
        placeholder = "12",
        style = GastroType.mono,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        error = if (valid == null && text.isNotEmpty()) "La propina va de 0 a $MAX_TIP_PERCENT %." else null,
    )
}

/**
 * The bill as a printed receipt: perforated top and bottom, DM Mono everywhere, dotted lines, and
 * the total in big Fraunces. Money comes in cents and is shown in pesos with [formatPesos].
 */
@Composable
private fun PrintedTicket(bill: Bill, recalculating: Boolean) {
    TicketCard(perforatedBottom = true, contentPadding = Spacing.xl, modifier = Modifier.alpha(if (recalculating) 0.6f else 1f)) {
        Text("GASTROFLOW", style = GastroType.labelCaps, color = Gastro.colors.text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Text(
            "MESA ${bill.table} · ${bill.id.uppercase()}",
            style = GastroType.mono,
            color = Gastro.colors.textMuted,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
        Text(formatDateTime(bill.createdAt), style = GastroType.mono, color = Gastro.colors.textMuted, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        DottedDivider(Modifier.padding(vertical = Spacing.l))
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            bill.lines.forEach { line ->
                Column {
                    Row {
                        Text("${line.quantity}×", style = GastroType.mono, color = Gastro.colors.text, modifier = Modifier.width(Spacing.xxl + Spacing.s))
                        Text(line.description, style = GastroType.mono, color = Gastro.colors.text, modifier = Modifier.weight(1f))
                        Text(formatPesos(line.amount), style = GastroType.mono, color = Gastro.colors.text, modifier = Modifier.padding(start = Spacing.s))
                    }
                    if (line.quantity > 1) {
                        Text(
                            "c/u ${formatPesos(line.unitPrice)}",
                            style = GastroType.mono,
                            color = Gastro.colors.textMuted,
                            modifier = Modifier.padding(start = Spacing.xxl + Spacing.s),
                        )
                    }
                }
            }
        }
        DottedDivider(Modifier.padding(vertical = Spacing.l))
        Amount("Subtotal", bill.subtotal)
        Amount("Propina ${bill.tipPercent} %", bill.tip)
        DottedDivider(Modifier.padding(vertical = Spacing.l))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("TOTAL", style = GastroType.labelCaps, color = Gastro.colors.textMuted, modifier = Modifier.weight(1f).padding(bottom = Spacing.s))
            Text(formatPesos(bill.total), style = GastroType.total, color = Gastro.colors.text)
        }
        if (bill.splitBetween > 1) {
            Text(
                "Entre ${bill.splitBetween}: ${formatPesos(bill.perPerson)} c/u",
                style = GastroType.monoStrong,
                color = Gastro.colors.text,
                modifier = Modifier.fillMaxWidth().padding(top = Spacing.s),
                textAlign = TextAlign.End,
            )
        }
        Text(
            "Gracias por su visita",
            style = GastroType.mono,
            color = Gastro.colors.textMuted,
            modifier = Modifier.fillMaxWidth().padding(top = Spacing.l),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Amount(label: String, cents: Long) {
    Row(Modifier.padding(vertical = Spacing.xs)) {
        Text(label, style = GastroType.mono, color = Gastro.colors.textMuted, modifier = Modifier.weight(1f))
        Text(formatPesos(cents), style = GastroType.mono, color = Gastro.colors.text)
    }
}

/**
 * The sober confirmation: an agave ring that closes and a check that draws itself (400 ms, emphasized
 * ease-out, no bounce), then the amount and the method.
 */
@Composable
private fun PaidConfirmation(bill: Bill, onDone: () -> Unit) {
    val ring = remember { Animatable(0f) }
    val check = remember { Animatable(0f) }
    LaunchedEffect(bill.id) {
        ring.animateTo(1f, tween(Motion.SCREEN, easing = Motion.Emphasized))
        check.animateTo(1f, tween(Motion.STATE, easing = Motion.Emphasized))
    }
    Column(
        Modifier.fillMaxSize().padding(Spacing.xl).navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Canvas(Modifier.size(120.dp).scale(0.94f + 0.06f * ring.value)) {
            val stroke = 6.dp.toPx()
            drawCircle(Palette.agave.copy(alpha = 0.10f * ring.value), radius = size.minDimension / 2 - stroke, center = Offset(size.width / 2, size.height / 2))
            drawArc(Palette.agave, -90f, 360f * ring.value, useCenter = false, style = Stroke(stroke, cap = StrokeCap.Round))
            val path = Path().apply {
                moveTo(size.width * 0.30f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.66f)
                lineTo(size.width * 0.72f, size.height * 0.38f)
            }
            if (check.value > 0f) {
                // Reveal the check from left to right.
                clipRect(right = size.width * (0.28f + 0.46f * check.value)) {
                    drawPath(path, Palette.agave, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        Spacer(Modifier.height(Spacing.xl))
        Text(formatPesos(bill.total), style = GastroType.total, color = Gastro.colors.text)
        Text(
            if (bill.method == PaymentMethod.CASH) "Cobrado en efectivo" else "Cobrado con tarjeta",
            style = GastroType.bodyStrong,
            color = Gastro.colors.text,
            modifier = Modifier.padding(top = Spacing.s),
        )
        Text(
            "Mesa ${bill.table} libre. Gracias por cuidarla.",
            style = GastroType.body,
            color = Gastro.colors.textMuted,
            modifier = Modifier.padding(top = Spacing.xs),
        )
        Spacer(Modifier.weight(1f))
        PrimaryButton("Volver al salón", onClick = onDone, icon = R.drawable.ic_table_restaurant, modifier = Modifier.fillMaxWidth())
    }
}

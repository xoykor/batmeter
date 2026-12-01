package com.xoykor.batmeter.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xoykor.batmeter.model.BatterySessionRecord
import com.xoykor.batmeter.model.LiveBatteryState
import com.xoykor.batmeter.model.SessionType
import com.xoykor.batmeter.ui.theme.AmberWarn
import com.xoykor.batmeter.ui.theme.CardBorder
import com.xoykor.batmeter.ui.theme.CardSurface
import com.xoykor.batmeter.ui.theme.CardSurfaceAlt
import com.xoykor.batmeter.ui.theme.CoralAlert
import com.xoykor.batmeter.ui.theme.CyanAccent
import com.xoykor.batmeter.ui.theme.EmeraldPrimary
import com.xoykor.batmeter.ui.theme.TextPrimary
import com.xoykor.batmeter.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun LiveScreen(
    state: LiveBatteryState,
    onDeleteSession: (Long) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SpacerTop()
            Text(
                text = "Telemetria ao Vivo & Sessões",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Corrente em tempo real + histórico de cargas parciais aprendidas",
                color = TextSecondary,
                fontSize = 12.sp
            )
        }

        // Gráfico em tempo real de corrente (mA)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, CardBorder),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val sign = if (state.currentMa >= 0f) "+" else ""
                        Text(
                            text = String.format(Locale.US, "Corrente: %s%.0f mA", sign, state.currentMa),
                            color = if (state.currentMa >= 0f) EmeraldPrimary else CoralAlert,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "Média: %s%.0f mA • %.3f V",
                                if (state.avgCurrentMa >= 0f) "+" else "",
                                state.avgCurrentMa,
                                state.voltageVolts
                            ),
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }

                    CurrentWaveformChart(
                        history = state.currentHistoryMa,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardSurfaceAlt)
                            .padding(8.dp)
                    )
                }
            }
        }

        // Cabeçalho do histórico
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sessões Parciais Salvas (${state.sessions.size})",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Mínimo: Δ ≥ 8%",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
        }

        if (state.sessions.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardSurface),
                    border = BorderStroke(1.dp, CardBorder),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Nenhuma sessão parcial concluída ainda.\nConecte o carregador em qualquer porcentagem (ex.: 30% → 75%) e desconecte quando quiser — a sessão é salva automaticamente e o cálculo vai ficando mais preciso a cada dia.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(state.sessions, key = { it.id }) { session ->
                SessionHistoryCard(
                    session = session,
                    nominalMah = state.deviceSpec.configuredNominalMah,
                    onDelete = { onDeleteSession(session.id) }
                )
            }
        }

        item {
            Box(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SpacerTop() {
    Box(modifier = Modifier.height(16.dp))
}

@Composable
private fun CurrentWaveformChart(history: List<Float>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        if (history.size < 2) return@Canvas
        val maxAbs = max(500f, history.maxOf { abs(it) })
        val zeroY = size.height / 2f

        // Linha zero
        drawLine(
            color = Color.White.copy(alpha = 0.15f),
            start = Offset(0f, zeroY),
            end = Offset(size.width, zeroY),
            strokeWidth = 1.5f
        )

        val stepX = size.width / (history.size - 1).coerceAtLeast(1)
        val path = Path()
        history.forEachIndexed { idx, value ->
            val x = idx * stepX
            val norm = (value / maxAbs).coerceIn(-1f, 1f)
            val y = zeroY - norm * (size.height * 0.44f)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val lineColor = if ((history.lastOrNull() ?: 0f) >= 0f) EmeraldPrimary else CyanAccent
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun SessionHistoryCard(
    session: BatterySessionRecord,
    nominalMah: Int,
    onDelete: () -> Unit
) {
    val isCharge = session.type == SessionType.CHARGE
    val badgeColor = when (session.qualityLabel) {
        "Alta" -> EmeraldPrimary
        "Média" -> CyanAccent
        else -> AmberWarn
    }
    val dateStr = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(session.endTimeMs))
    val durMin = ((session.endTimeMs - session.startTimeMs) / 60_000L).coerceAtLeast(1)
    val impliedPct = ((session.impliedCapacityMah / nominalMah) * 100.0).toFloat()

    Card(
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isCharge) {
                            "Carga ${session.startPct}% → ${session.endPct}% (+${session.deltaPct}%)"
                        } else {
                            "Uso ${session.startPct}% → ${session.endPct}% (-${session.deltaPct}%)"
                        },
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = session.qualityLabel,
                        color = badgeColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColor.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Text(
                    text = String.format(
                        Locale.US,
                        "Estimativa: %d mAh (%.1f%%) • Medido: %.0f mAh em %d min",
                        session.impliedCapacityMah.roundToInt(),
                        impliedPct,
                        if (session.integratedMah > 10.0) session.integratedMah else (session.counterDeltaMah ?: 0.0),
                        durMin
                    ),
                    color = CyanAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )

                Text(
                    text = String.format(
                        Locale.US,
                        "%s • %s • Média %.0f mA • %.1f°C%s",
                        dateStr,
                        session.method.label,
                        session.avgCurrentMa,
                        session.avgTempC,
                        if (session.isCleanLinearWindow) " • Janela linear" else ""
                    ),
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }

            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Remover sessão",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

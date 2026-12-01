package com.xoykor.batmeter.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import java.util.Locale
import kotlin.math.abs

@Composable
fun HealthScreen(
    state: LiveBatteryState,
    onRequestBatteryOptimization: () -> Unit,
    onStartService: () -> Unit
) {
    val est = state.healthEstimate
    val spec = state.deviceSpec
    val active = state.activeSession

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Cabeçalho do dispositivo
        Column {
            Text(
                text = "BatMeter • Saúde Contínua",
                color = CyanAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = spec.modelName.ifBlank { "Android Device" },
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Referência nominal: ${spec.configuredNominalMah} mAh" +
                    (spec.batteryPartCode?.let { " • Cód. $it" } ?: ""),
                color = TextSecondary,
                fontSize = 12.sp
            )
        }

        // Alerta amigável caso Samsung / Android restrinja segundo plano ou serviço parado
        if (!state.serviceRunning || !state.ignoringBatteryOptimizations) {
            Card(
                colors = CardDefaults.cardColors(containerColor = AmberWarn.copy(alpha = 0.12f)),
                border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = AmberWarn)
                        Text(
                            text = if (!state.serviceRunning) {
                                "Monitoramento em 2º plano pausado"
                            } else {
                                "Libere a execução em 2º plano (One UI)"
                            },
                            color = AmberWarn,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                    Text(
                        text = if (!state.ignoringBatteryOptimizations) {
                            "A Samsung costuma pausar apps em segundo plano durante o carregamento. Libere \"Sem restrições\" para capturar todas as cargas parciais."
                        } else {
                            "Inicie o serviço contínuo para medir cargas parciais sem precisar ficar com o app aberto."
                        },
                        color = TextPrimary,
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!state.serviceRunning) {
                            Button(
                                onClick = onStartService,
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(" Iniciar Coleta", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (!state.ignoringBatteryOptimizations) {
                            OutlinedButton(
                                onClick = onRequestBatteryOptimization,
                                border = BorderStroke(1.dp, AmberWarn)
                            ) {
                                Text("Liberar App", color = AmberWarn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Cartão Principal: Medidor Circular de Saúde + Capacidade Estimada
        val healthColor = when {
            est.healthPercent == null -> CyanAccent
            est.healthPercent >= 85f -> EmeraldPrimary
            est.healthPercent >= 75f -> AmberWarn
            else -> CoralAlert
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = CardSurface),
            border = BorderStroke(1.dp, CardBorder),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(180.dp)
                ) {
                    val progress = ((est.healthPercent ?: state.levelPct.toFloat()) / 100f).coerceIn(0f, 1f)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 16.dp.toPx()
                        val diameter = size.minDimension - stroke
                        val topLeft = Offset(stroke / 2f, stroke / 2f)
                        drawArc(
                            color = CardSurfaceAlt,
                            startAngle = 140f,
                            sweepAngle = 260f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(diameter, diameter),
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = healthColor,
                            startAngle = 140f,
                            sweepAngle = 260f * progress,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(diameter, diameter),
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (est.healthPercent != null && est.estimatedCapacityMah != null) {
                            Text(
                                text = String.format(Locale.US, "%.1f%%", est.healthPercent),
                                color = healthColor,
                                fontSize = 36.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "${est.estimatedCapacityMah} mAh",
                                color = TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            est.uncertaintyMah?.let { err ->
                                Text(
                                    text = "±$err mAh",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        } else {
                            Text(
                                text = "${state.levelPct}%",
                                color = CyanAccent,
                                fontSize = 34.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Calibrando…",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Use normalmente",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Barra de Confiança Estatística
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = est.confidenceLabel,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${est.confidencePercent}% confiança",
                            color = healthColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (est.confidencePercent / 100f).coerceIn(0f, 1f) },
                        color = healthColor,
                        trackColor = CardSurfaceAlt,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "%d sessões parciais aprendidas • %.2f ciclos equivalentes acumulados",
                            est.usedSessionCount,
                            est.effectiveCycles
                        ),
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Card de Leitura Imediata / Chip vs Sessão em Andamento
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        if (active.isTracking && !active.waitingFirstTick) Icons.Rounded.BatteryChargingFull else Icons.Rounded.Info,
                        contentDescription = null,
                        tint = CyanAccent
                    )
                    Text(
                        text = "Sessão Atual (Sem Ritual 0→100%)",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }

                if (!active.isTracking || active.waitingFirstTick) {
                    Text(
                        text = if (state.isCharging) {
                            "Carregamento detectado em ${active.initialPct}%. Aguardando a próxima virada para ${active.initialPct + 1}% para travar a borda exata e eliminar erro inicial."
                        } else {
                            "Monitorando em segundo plano (${state.levelPct}%). Basta conectar o carregador em qualquer momento do dia — cada carga ≥ 8% refina sua capacidade real."
                        },
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                } else {
                    val delta = abs(active.currentPct - active.anchorPct)
                    val sign = if (active.type == SessionType.CHARGE) "+" else "-"
                    Text(
                        text = String.format(
                            Locale.US,
                            "%s ancorada em %d%% → %d%% (%s%d%%) • %.1f mAh medidos%s",
                            active.type.label,
                            active.anchorPct,
                            active.currentPct,
                            sign,
                            delta,
                            active.accumulatedMah,
                            if (delta < 8) " (precisa ≥ 8% para salvar)" else " • Pronta para salvar!"
                        ),
                        color = if (delta >= 8) EmeraldPrimary else TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    active.liveImpliedCapacityMah?.let { liveEst ->
                        Text(
                            text = "Estimativa preliminar desta sessão: ~$liveEst mAh" +
                                if (active.hasLockedLinearWindow) " (janela linear CC travada em 93%)" else "",
                            color = CyanAccent,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // Grade de Cards Técnicos: Resistência Interna, Leitura Instantânea, Corrente/Temp
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricMiniCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Speed,
                title = "Resistência Interna",
                value = est.medianResistanceMohm?.let { "$it mΩ" } ?: "—",
                subtitle = est.resistanceStatus,
                accent = if ((est.medianResistanceMohm ?: 0) > 250) AmberWarn else EmeraldPrimary
            )
            MetricMiniCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.CheckCircle,
                title = "Contador HW (Chip)",
                value = state.instantHardwareEstimatedMah?.let { "$it mAh" }
                    ?: if (state.hardwareCounterMah > 0) "${state.hardwareCounterMah} mAh" else "N/D",
                subtitle = if (spec.supportsHardwareCounter) {
                    "Carga atual: ${state.hardwareCounterMah} mAh"
                } else {
                    "Usando integração I·dt"
                },
                accent = CyanAccent
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val sign = if (state.currentMa >= 0f) "+" else ""
            MetricMiniCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Bolt,
                title = state.statusText,
                value = String.format(Locale.US, "%s%.0f mA", sign, state.currentMa),
                subtitle = String.format(
                    Locale.US,
                    "%.2f W • %.3f V",
                    abs(state.powerWatts),
                    state.voltageVolts
                ),
                accent = if (state.isCharging) EmeraldPrimary else CyanAccent
            )
            MetricMiniCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Thermostat,
                title = "Temperatura",
                value = String.format(Locale.US, "%.1f °C", state.tempCelsius),
                subtitle = state.timeEstimateText ?: state.sourceText,
                accent = if (state.tempCelsius >= 40f) CoralAlert else AmberWarn
            )
        }

        Text(
            text = "Dica: quanto mais cargas parciais de amplitudes variadas (ex.: 20%→80%, 35%→90%) você fizer no uso comum, menor fica a barra de erro ±mAh.",
            color = TextSecondary,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MetricMiniCard(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    subtitle: String,
    accent: Color
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                Text(title, color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
            Text(value, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = TextSecondary, fontSize = 11.sp, maxLines = 2)
        }
    }
}

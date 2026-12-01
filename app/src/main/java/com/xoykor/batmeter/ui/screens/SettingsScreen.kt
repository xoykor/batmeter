package com.xoykor.batmeter.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xoykor.batmeter.model.LiveBatteryState
import com.xoykor.batmeter.ui.theme.CardBorder
import com.xoykor.batmeter.ui.theme.CardSurface
import com.xoykor.batmeter.ui.theme.CardSurfaceAlt
import com.xoykor.batmeter.ui.theme.CoralAlert
import com.xoykor.batmeter.ui.theme.CyanAccent
import com.xoykor.batmeter.ui.theme.EmeraldPrimary
import com.xoykor.batmeter.ui.theme.TextPrimary
import com.xoykor.batmeter.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    state: LiveBatteryState,
    onSetNominalMah: (Int) -> Unit,
    onToggleService: (Boolean) -> Unit,
    onToggleAutoStart: (Boolean) -> Unit,
    onRequestBatteryOpt: () -> Unit,
    onExportJson: () -> Unit,
    onResetHistory: () -> Unit
) {
    val spec = state.deviceSpec
    var customInput by remember(spec.configuredNominalMah) {
        mutableStateOf(spec.configuredNominalMah.toString())
    }
    var showResetConfirm by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Ajustes & Perfil da Bateria",
            color = TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )

        statusBanner?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = EmeraldPrimary.copy(alpha = 0.14f)),
                border = BorderStroke(1.dp, EmeraldPrimary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = msg,
                    color = EmeraldPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Card de Capacidade Nominal (Preset A13 4G + PowerProfile + Manual)
        Card(
            colors = CardDefaults.cardColors(containerColor = CardSurface),
            border = BorderStroke(1.dp, CardBorder),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Capacidade Nominal de Fábrica", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    text = "Dispositivo: ${spec.modelName}\n" +
                        "PowerProfile Android: ${spec.powerProfileCapacityMah?.let { "$it mAh" } ?: "Não informado"} • " +
                        "Escala de corrente: ${spec.unitDetectedLabel}",
                    color = TextSecondary,
                    fontSize = 11.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickCapChip(
                        label = "A13 Típica (5000)",
                        selected = spec.configuredNominalMah == 5000,
                        modifier = Modifier.weight(1f)
                    ) {
                        onSetNominalMah(5000)
                        statusBanner = "Capacidade nominal definida para 5000 mAh (Típica Galaxy A13 4G)."
                    }
                    QuickCapChip(
                        label = "A13 Rated (4900)",
                        selected = spec.configuredNominalMah == 4900,
                        modifier = Modifier.weight(1f)
                    ) {
                        onSetNominalMah(4900)
                        statusBanner = "Capacidade nominal definida para 4900 mAh (Mínima rotulada na célula)."
                    }
                    QuickCapChip(
                        label = "4000 mAh",
                        selected = spec.configuredNominalMah == 4000,
                        modifier = Modifier.weight(1f)
                    ) {
                        onSetNominalMah(4000)
                        statusBanner = "Capacidade nominal definida para 4000 mAh."
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customInput,
                        onValueChange = { customInput = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("Personalizado (mAh)", fontSize = 12.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val parsed = customInput.toIntOrNull()
                            if (parsed != null && parsed in 800..15000) {
                                onSetNominalMah(parsed)
                                statusBanner = "Capacidade nominal atualizada para $parsed mAh."
                            } else {
                                statusBanner = "Informe um valor entre 800 e 15000 mAh."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CyanAccent)
                    ) {
                        Text("Aplicar", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Card de Serviço e Permissões
        Card(
            colors = CardDefaults.cardColors(containerColor = CardSurface),
            border = BorderStroke(1.dp, CardBorder),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Coleta em Segundo Plano", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Serviço de monitoramento ativo", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("Registra cargas parciais mesmo com a tela desligada.", color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(checked = state.serviceRunning, onCheckedChange = onToggleService)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Iniciar automaticamente no boot / carregador", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("Retoma a medição quando o celular reinicia ou conecta no cabo.", color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(checked = state.autoStartEnabled, onCheckedChange = onToggleAutoStart)
                }

                OutlinedButton(
                    onClick = onRequestBatteryOpt,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (state.ignoringBatteryOptimizations) {
                            "Otimização de bateria já desativada ✓"
                        } else {
                            "Permitir uso irrestrito em 2º plano (One UI)"
                        },
                        color = if (state.ignoringBatteryOptimizations) EmeraldPrimary else CyanAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Card Dados & Exportação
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
                Text("Histórico & Calibração", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onExportJson()
                            statusBanner = "Relatório JSON copiado para a área de transferência."
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Copiar JSON", color = CyanAccent, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { showResetConfirm = true },
                        border = BorderStroke(1.dp, CoralAlert),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Zerar Dados", color = CoralAlert, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Zerar histórico aprendido?") },
            text = { Text("Todas as sessões parciais e medições de resistência interna salvas serão apagadas para recomeçar a calibração do zero.") },
            confirmButton = {
                TextButton(onClick = {
                    showResetConfirm = false
                    onResetHistory()
                    statusBanner = "Histórico zerado com sucesso."
                }) {
                    Text("Apagar tudo", color = CoralAlert, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun QuickCapChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) EmeraldPrimary.copy(alpha = 0.22f) else CardSurfaceAlt)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (selected) EmeraldPrimary else TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

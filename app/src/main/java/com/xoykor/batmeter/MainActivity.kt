package com.xoykor.batmeter

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xoykor.batmeter.data.PrefsStore
import com.xoykor.batmeter.service.BatteryMonitorService
import com.xoykor.batmeter.ui.BatMeterViewModel
import com.xoykor.batmeter.ui.screens.HealthScreen
import com.xoykor.batmeter.ui.screens.LiveScreen
import com.xoykor.batmeter.ui.screens.SettingsScreen
import com.xoykor.batmeter.ui.theme.BatMeterTheme
import com.xoykor.batmeter.ui.theme.BgDeep
import com.xoykor.batmeter.ui.theme.CardSurface
import com.xoykor.batmeter.ui.theme.CyanAccent
import com.xoykor.batmeter.ui.theme.EmeraldPrimary
import com.xoykor.batmeter.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {

    private val viewModel: BatMeterViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (PrefsStore(this).isAutoStartEnabled()) {
            runCatching { BatteryMonitorService.start(this) }
        }

        setContent {
            BatMeterTheme {
                BatMeterApp(
                    viewModel = viewModel,
                    onRequestBatteryOptimization = { requestIgnoreBatteryOptimization() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshNow()
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimization() {
        runCatching {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }
}

@Composable
private fun BatMeterApp(
    viewModel: BatMeterViewModel,
    onRequestBatteryOptimization: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    DisposableEffect(Unit) {
        BatteryMonitorService.uiActiveCount++
        onDispose {
            BatteryMonitorService.uiActiveCount = (BatteryMonitorService.uiActiveCount - 1).coerceAtLeast(0)
        }
    }

    Scaffold(
        containerColor = BgDeep,
        bottomBar = {
            NavigationBar(containerColor = CardSurface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.BatterySaver, contentDescription = "Saúde") },
                    label = { Text("Saúde") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = EmeraldPrimary,
                        selectedTextColor = EmeraldPrimary,
                        indicatorColor = EmeraldPrimary.copy(alpha = 0.16f),
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.AutoMirrored.Rounded.ShowChart, contentDescription = "Ao Vivo") },
                    label = { Text("Ao Vivo") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CyanAccent,
                        selectedTextColor = CyanAccent,
                        indicatorColor = CyanAccent.copy(alpha = 0.16f),
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.Tune, contentDescription = "Ajustes") },
                    label = { Text("Ajustes") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CyanAccent,
                        selectedTextColor = CyanAccent,
                        indicatorColor = CyanAccent.copy(alpha = 0.16f),
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary
                    )
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep)
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> HealthScreen(
                    state = state,
                    onRequestBatteryOptimization = onRequestBatteryOptimization,
                    onStartService = viewModel::startMonitoringService
                )
                1 -> LiveScreen(
                    state = state,
                    onDeleteSession = viewModel::deleteSession
                )
                else -> SettingsScreen(
                    state = state,
                    onSetNominalMah = viewModel::setConfiguredNominalMah,
                    onToggleService = { enabled ->
                        if (enabled) viewModel.startMonitoringService() else viewModel.stopMonitoringService()
                    },
                    onToggleAutoStart = viewModel::setAutoStartEnabled,
                    onRequestBatteryOpt = onRequestBatteryOptimization,
                    onExportJson = { viewModel.copyExportJson() },
                    onResetHistory = viewModel::resetHistory
                )
            }
        }
    }
}

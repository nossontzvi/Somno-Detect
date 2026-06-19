package com.example.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.SleepSession
import com.example.ui.viewmodel.SleepViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

private val CardIndigo = Color(0xFF1E293B)
private val AccentGold = Color(0xFFFCD34D)
private val NebulaTeal = Color(0xFF38BDF8)
private val StellarCyan = Color(0xFF22D3EE)
private val SoftPurple = Color(0xFFC084FC)

@Composable
fun SettingsScreen(
    viewModel: SleepViewModel,
    onClose: () -> Unit,
    onOpenDeveloperConsole: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()

    val prefs = remember { context.getSharedPreferences("SomnoDetectPrefs", Context.MODE_PRIVATE) }

    // State bindings
    var healthConnectSyncEnabled by remember { mutableStateOf(prefs.getBoolean("health_connect_sync_enabled", true)) }
    
    var movementThreshold by remember { mutableStateOf(prefs.getFloat("sensor_movement_threshold", 0.05f)) }
    var darknessThreshold by remember { mutableStateOf(prefs.getFloat("sensor_darkness_threshold", 5.0f)) }
    var sleepTargetHours by remember { mutableStateOf(prefs.getFloat("sleep_duration_target_hours", 8.0f)) }
    var usualBedHour by remember { mutableStateOf(prefs.getFloat("usual_bedtime_hour", 23f)) }
    var usualWakeHour by remember { mutableStateOf(prefs.getFloat("usual_wake_hour", 7f)) }

    // Dialog state for factory reset confirmation
    var showResetConfirmation by remember { mutableStateOf(false) }

    var isHealthConnectAvailable by remember { mutableStateOf(com.example.service.HealthConnectManager.isAvailable(context)) }
    var hasHealthConnectPermissions by remember { mutableStateOf(false) }

    val requestPermissionContract = androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()
    val requestPermissionsLauncher = androidx.activity.compose.rememberLauncherForActivityResult(requestPermissionContract) { granted ->
        hasHealthConnectPermissions = granted.containsAll(com.example.service.HealthConnectManager.permissions)
        if (hasHealthConnectPermissions) {
            Toast.makeText(context, "Health Connect permissions granted!", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Health Connect permissions missing.", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(isHealthConnectAvailable) {
        if (isHealthConnectAvailable) {
            hasHealthConnectPermissions = com.example.service.HealthConnectManager.hasPermissions(context)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Section Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "System Preferences",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            TextButton(onClick = onClose) {
                Text("Done", color = NebulaTeal, fontWeight = FontWeight.Bold)
            }
        }

        // 1. AI & Sensor Calibration (Sliders)
        SettingsCard(title = "AI & Sensor Calibration", icon = Icons.Rounded.Tune, iconColor = NebulaTeal) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Movement Sensitivity Slider
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Movement Noise Filter",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Minimum accelerometer delta considered active. Prevents restless pets or bed shifting from triggering false sleep metrics.",
                                color = Color.LightGray,
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.fillMaxWidth(0.85f)
                            )
                        }
                        Text(
                            text = String.format(Locale.getDefault(), "%.3f G", movementThreshold),
                            color = AccentGold,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Slider(
                        value = movementThreshold,
                        onValueChange = {
                            movementThreshold = it
                            prefs.edit().putFloat("sensor_movement_threshold", it).apply()
                        },
                        valueRange = 0.005f..0.25f,
                        colors = SliderDefaults.colors(
                            thumbColor = AccentGold,
                            activeTrackColor = NebulaTeal,
                            inactiveTrackColor = Color.DarkGray
                        ),
                        modifier = Modifier.testTag("movement_threshold_slider")
                    )
                }

                Divider(color = Color.White.copy(alpha = 0.05f))

                // Light / Darkness Sensitivity Slider
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Darkness Ambient Threshold",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Lux levels below this value are treated as absolute bedtime darkness, neutralizing streetlights or screen glare.",
                                color = Color.LightGray,
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.fillMaxWidth(0.85f)
                            )
                        }
                        Text(
                            text = String.format(Locale.getDefault(), "%.1f lx", darknessThreshold),
                            color = AccentGold,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Slider(
                        value = darknessThreshold,
                        onValueChange = {
                            darknessThreshold = it
                            prefs.edit().putFloat("sensor_darkness_threshold", it).apply()
                        },
                        valueRange = 0.2f..30.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = AccentGold,
                            activeTrackColor = NebulaTeal,
                            inactiveTrackColor = Color.DarkGray
                        ),
                        modifier = Modifier.testTag("darkness_threshold_slider")
                    )
                }

                Divider(color = Color.White.copy(alpha = 0.05f))

                // Reset Factory parameters
                Button(
                    onClick = { showResetConfirmation = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White.copy(alpha = 0.15f),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("factory_reset_weights_button")
                ) {
                    Icon(imageVector = Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Calibrate Sensor Profile", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }

        // State bindings for toggles
        var isTargetSleepEnabled by remember { mutableStateOf(prefs.getBoolean("enable_target_sleep", true)) }
        var isMinSleepEnabled by remember { mutableStateOf(prefs.getBoolean("enable_minimum_sleep", true)) }
        var minimumSleepHours by remember { mutableStateOf(prefs.getFloat("minimum_sleep_hours", 6.0f)) }

        // 3. Metrics & Targets
        SettingsCard(title = "Sleep & Health Targets", icon = Icons.Rounded.TrendingUp, iconColor = AccentGold) {
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Enable Target Sleep Goal", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Switch(checked = isTargetSleepEnabled, onCheckedChange = { isTargetSleepEnabled = it; prefs.edit().putBoolean("enable_target_sleep", it).apply() }, colors = SwitchDefaults.colors(checkedThumbColor = AccentGold))
                }
                
                if (isTargetSleepEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Daily Sleep Target",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Define your sleep hours target to evaluate your overnight sleep debt.",
                                color = Color.LightGray,
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.fillMaxWidth(0.85f)
                            )
                        }
                        Text(
                            text = String.format(Locale.getDefault(), "%.1fh", sleepTargetHours),
                            color = AccentGold,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Slider(
                        value = sleepTargetHours,
                        onValueChange = {
                            sleepTargetHours = it
                            prefs.edit().putFloat("sleep_duration_target_hours", it).apply()
                        },
                        valueRange = 4.0f..12.0f,
                        steps = 15, // 0.5h increments
                        colors = SliderDefaults.colors(
                            thumbColor = AccentGold,
                            activeTrackColor = AccentGold,
                            inactiveTrackColor = Color.DarkGray
                        ),
                        modifier = Modifier.testTag("sleep_duration_target_slider")
                    )
                }

                Divider(color = Color.White.copy(alpha = 0.05f), modifier = Modifier.padding(vertical = 12.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Enable Minimum Sleep Cutoff", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Switch(checked = isMinSleepEnabled, onCheckedChange = { isMinSleepEnabled = it; prefs.edit().putBoolean("enable_minimum_sleep", it).apply() }, colors = SwitchDefaults.colors(checkedThumbColor = NebulaTeal))
                }
                
                if (isMinSleepEnabled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Minimum Sleep Threshold",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Filters out sessions shorter than this to omit casual daytime naps from primary sleep debt algorithms.",
                                color = Color.LightGray,
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.fillMaxWidth(0.85f)
                            )
                        }
                        Text(
                            text = String.format(Locale.getDefault(), "%.1fh", minimumSleepHours),
                            color = NebulaTeal,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Slider(
                        value = minimumSleepHours,
                        onValueChange = {
                            minimumSleepHours = it
                            prefs.edit().putFloat("minimum_sleep_hours", it).apply()
                        },
                        valueRange = 2.0f..10.0f,
                        steps = 15,
                        colors = SliderDefaults.colors(
                            thumbColor = NebulaTeal,
                            activeTrackColor = NebulaTeal,
                            inactiveTrackColor = Color.DarkGray
                        ),
                        modifier = Modifier.testTag("minimum_sleep_slider")
                    )
                }

                Divider(color = Color.White.copy(alpha = 0.05f), modifier = Modifier.padding(vertical = 12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Typical Bedtime",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Used to ruthlessly reject false sleep detections during the day.",
                            color = Color.LightGray,
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.fillMaxWidth(0.85f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                
                val bedHourInt = usualBedHour.toInt()
                val bedMinuteInt = ((usualBedHour - bedHourInt) * 60).roundToInt()
                
                Button(
                    onClick = { 
                        android.app.TimePickerDialog(
                            context,
                            { _, hourOfDay, minute ->
                                val newValue = hourOfDay.toFloat() + (minute.toFloat() / 60f)
                                usualBedHour = newValue
                                prefs.edit().putFloat("usual_bedtime_hour", newValue).apply()
                            },
                            bedHourInt,
                            bedMinuteInt,
                            false
                        ).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                    border = androidx.compose.foundation.BorderStroke(1.dp, StellarCyan),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(String.format(Locale.getDefault(), "%02d:%02d", bedHourInt, bedMinuteInt), color = StellarCyan, fontSize = 24.sp, fontWeight = FontWeight.Black)
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Typical Wake Time",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                
                val wakeHourInt = usualWakeHour.toInt()
                val wakeMinuteInt = ((usualWakeHour - wakeHourInt) * 60).roundToInt()
                
                Button(
                    onClick = { 
                        android.app.TimePickerDialog(
                            context,
                            { _, hourOfDay, minute ->
                                val newValue = hourOfDay.toFloat() + (minute.toFloat() / 60f)
                                usualWakeHour = newValue
                                prefs.edit().putFloat("usual_wake_hour", newValue).apply()
                            },
                            wakeHourInt,
                            wakeMinuteInt,
                            false
                        ).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                    border = androidx.compose.foundation.BorderStroke(1.dp, StellarCyan),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(String.format(Locale.getDefault(), "%02d:%02d", wakeHourInt, wakeMinuteInt), color = StellarCyan, fontSize = 24.sp, fontWeight = FontWeight.Black)
                }
            }
        }

        // 4. Background Management (Health Connect)
        SettingsCard(title = "Background Management", icon = Icons.Rounded.Favorite, iconColor = StellarCyan) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Global Health Connect Sync",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Allows the background engine to securely write sleep intervals to Android's built-in central health ecosystem automatically.",
                            color = Color.LightGray,
                            fontSize = 14.sp,
                            lineHeight = 18.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Switch(
                        checked = healthConnectSyncEnabled,
                        onCheckedChange = {
                            healthConnectSyncEnabled = it
                            prefs.edit().putBoolean("health_connect_sync_enabled", it).apply()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = StellarCyan,
                            checkedTrackColor = StellarCyan.copy(alpha = 0.3f)
                        ),
                        modifier = Modifier.testTag("health_connect_sync_switch")
                    )
                }

                // Render Health Connect Sync Card inside Background Management (collapsible)
                val latestSession = if (sessions.isNotEmpty()) sessions.first() else null
                HealthConnectSyncCard(
                    isAvailable = isHealthConnectAvailable,
                    hasPermissions = hasHealthConnectPermissions,
                    onRequestPermissions = {
                        try {
                            requestPermissionsLauncher.launch(com.example.service.HealthConnectManager.permissions)
                        } catch (e: Exception) {
                            // Try falling back to system intent
                            try {
                                val intent = Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").apply {
                                    putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
                                }
                                context.startActivity(intent)
                            } catch (ex: Exception) {
                                Toast.makeText(context, "Cannot open Health Connect.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onSyncLatest = {
                        if (!healthConnectSyncEnabled) {
                            Toast.makeText(context, "Sync disabled above.", Toast.LENGTH_LONG).show()
                        } else {
                            latestSession?.let { session ->
                                val start = if (session.isCorrected) session.actualBedtime ?: session.estimatedBedtime else session.estimatedBedtime
                                val end = if (session.isCorrected) session.actualWakeTime ?: session.estimatedWakeTime else session.estimatedWakeTime
                                val notes = if (session.isCorrected) "Corrected sleep pattern estimated & tuned by SomnoDetect" else "Estimated sleep pattern by SomnoDetect"
                                coroutineScope.launch {
                                    val success = com.example.service.HealthConnectManager.writeSleepSession(context, start, end, notes)
                                    if (success) {
                                        Toast.makeText(context, "Latest sleep event successfully synchronized to Health Connect!", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "Sync failed.", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                    },
                    latestSession = latestSession
                )
            }
        }

        // 5. Data Control & CSV Export
        SettingsCard(title = "Data Portability", icon = Icons.Rounded.SaveAlt, iconColor = StellarCyan) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Export Logs to CSV",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Generate and share a fully structured spreadsheet detailing sleep offsets, lux settings, raw sensor variances, and user adjustments for personal graphing templates.",
                    color = Color.LightGray,
                    fontSize = 14.sp,
                    lineHeight = 18.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = {
                        if (sessions.isEmpty()) {
                            Toast.makeText(context, "No sleep logs are available yet.", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val csv = generateCsvData(sessions)
                        shareCsvData(context, csv)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NebulaTeal, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("export_csv_button")
                ) {
                    Icon(imageVector = Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Share Sleep Logs Spreadsheets (CSV)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }

        // 6. Developer Console & Calibration Tools Link
        SettingsCard(title = "Developer & Calibration Tools", icon = Icons.Rounded.DeveloperMode, iconColor = SoftPurple) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Advanced Hardware Diagnostics",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Access physical sensor monitors, real-time gradient descent weight graphs, and background sleep pattern emulators to verify AI adaptivity in the emulator.",
                    color = Color.LightGray,
                    fontSize = 14.sp,
                    lineHeight = 18.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onOpenDeveloperConsole,
                    colors = ButtonDefaults.buttonColors(containerColor = SoftPurple, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("launch_developer_console_button")
                ) {
                    Icon(imageVector = Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Launch Developer Console", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }

    // Reset weights warning alert dialog
    if (showResetConfirmation) {
        AlertDialog(
            onDismissRequest = { showResetConfirmation = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = NebulaTeal,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Select Sensor Calibration", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Text(
                    "You are about to recalibrate the local machine learning coefficients. Select standard database default values or presets highly optimized for Samsung Galaxy S24 Ultra high-sensitivity sensors.",
                    color = Color.LightGray,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.resetModelWeights(isS24Ultra = true)
                            // Calibrate physical sensor sliders for Galaxy S24 Ultra hardware
                            movementThreshold = 0.02f
                            darknessThreshold = 0.8f
                            prefs.edit()
                                .putFloat("sensor_movement_threshold", 0.02f)
                                .putFloat("sensor_darkness_threshold", 0.8f)
                                .apply()

                            showResetConfirmation = false
                            Toast.makeText(context, "Calibrated with S24 Ultra presets! Physical thresholds adjusted.", Toast.LENGTH_LONG).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = Color(0xFF1E293B)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp).testTag("reset_s24_ultra_button")
                    ) {
                        Icon(imageVector = Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("S24 Ultra Calibration Presets", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            viewModel.resetModelWeights(isS24Ultra = false)
                            // Standard defaults
                            movementThreshold = 0.05f
                            darknessThreshold = 5.0f
                            prefs.edit()
                                .putFloat("sensor_movement_threshold", 0.05f)
                                .putFloat("sensor_darkness_threshold", 5.0f)
                                .apply()

                            showResetConfirmation = false
                            Toast.makeText(context, "Model reset to standard system parameters.", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.15f),
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp).testTag("reset_standard_button")
                    ) {
                        Text("Standard System Defaults", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }

                    TextButton(
                        onClick = { showResetConfirmation = false },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Cancel", color = Color.Gray)
                    }
                }
            },
            dismissButton = null,
            containerColor = CardIndigo,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.testTag("reset_weights_confirmation_dialog")
        )
    }
}

@Composable
fun SettingsCard(
    title: String,
    icon: ImageVector,
    iconColor: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardIndigo),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title.uppercase(Locale.getDefault()),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 1.0.sp
                )
            }
            content()
        }
    }
}

private fun generateCsvData(sessions: List<SleepSession>): String {
    val builder = StringBuilder()
    // Headers
    builder.append("Session_ID,Date,ScreenOffTime,ScreenOnTime,AmbientLight_Lux,DeviceMovement_m/s2,EstimatedBedtime,EstimatedWakeTime,ActualBedtime,ActualWakeTime,IsCorrected\n")
    
    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    for (s in sessions) {
        val screenOffStr = sdf.format(Date(s.screenOffTime))
        val screenOnStr = sdf.format(Date(s.screenOnTime))
        val estBedStr = sdf.format(Date(s.estimatedBedtime))
        val estWakeStr = sdf.format(Date(s.estimatedWakeTime))
        val actBedStr = if (s.actualBedtime != null) sdf.format(Date(s.actualBedtime)) else "N/A"
        val actWakeStr = if (s.actualWakeTime != null) sdf.format(Date(s.actualWakeTime)) else "N/A"
        
        builder.append(
            "${s.id},${s.date},$screenOffStr,$screenOnStr,${s.ambientLight},${s.deviceMovement},$estBedStr,$estWakeStr,$actBedStr,$actWakeStr,${s.isCorrected}\n"
        )
    }
    return builder.toString()
}

private fun shareCsvData(context: Context, csvText: String) {
    try {
        val sendIntent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, csvText)
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SomnoDetect_SleepRecords.csv")
        }
        val shareIntent = Intent.createChooser(sendIntent, "Export Sleep Logs").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(shareIntent)
    } catch (e: Exception) {
        Toast.makeText(context, "Sharing failed: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

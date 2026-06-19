package com.example.ui

import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import kotlinx.coroutines.launch
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ModelWeights
import com.example.data.SleepSession
import com.example.ui.viewmodel.SleepViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Celestial Midnight / Luxury Space Dark Palette
private val SpaceBgStart = Color(0xFF030712) // Near black
private val SpaceBgEnd = Color(0xFF0B1530) // Rich galactic indigo-blue
private val CardIndigo = Color(0xFF1E293B) // Dark slate-indigo card background
private val AccentGold = Color(0xFFFCD34D) // Cozy starlight amber
private val NebulaTeal = Color(0xFF38BDF8) // Soft futuristic sky-blue
private val StellarCyan = Color(0xFF22D3EE) // Bright aqua-cyan
private val SoftPurple = Color(0xFFC084FC) // Midnight violet accents

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepDashboardScreen(
    viewModel: SleepViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val latestSession by viewModel.latestSession.collectAsStateWithLifecycle()
    val weights by viewModel.modelWeights.collectAsStateWithLifecycle()

    // Screen State Toggle for Settings
    var isSettingsOpen by remember { mutableStateOf(false) }
    var isDeveloperSettingsOpen by remember { mutableStateOf(false) }
    
    // Active Tab in Dashboard (0: Sleep Hub, 1: Sleep Statistics)
    var activeTab by remember { mutableStateOf(0) }

    // Read sleep target hours from SharedPreferences dynamically
    val prefs = remember { context.getSharedPreferences("SomnoDetectPrefs", android.content.Context.MODE_PRIVATE) }
    var sleepTargetHoursState by remember { mutableStateOf(prefs.getFloat("sleep_duration_target_hours", 8.0f)) }
    var minSleepHoursState by remember { mutableStateOf(prefs.getFloat("minimum_sleep_hours", 6.0f)) }

    DisposableEffect(context) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == "sleep_duration_target_hours") {
                sleepTargetHoursState = p.getFloat("sleep_duration_target_hours", 8.0f)
            } else if (key == "minimum_sleep_hours") {
                minSleepHoursState = p.getFloat("minimum_sleep_hours", 6.0f)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    // Battery Optimization Dialog state
    var showBatteryOptimizationDialog by remember { mutableStateOf(false) }
    var showHealthConnectDialog by remember { mutableStateOf(false) }

    // Check battery optimization on startup
    LaunchedEffect(Unit) {
        val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        if (powerManager != null) {
            val isIgnoring = powerManager.isIgnoringBatteryOptimizations(context.packageName)
            if (!isIgnoring) {
                showBatteryOptimizationDialog = true
            }
        }
    }

    // Health Connect connection state
    var isHealthConnectAvailable by remember { mutableStateOf(com.example.service.HealthConnectManager.isAvailable(context)) }
    var hasHealthConnectPermissions by remember { mutableStateOf(false) }

    val requestPermissionContract = androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()
    val requestPermissionsLauncher = rememberLauncherForActivityResult(requestPermissionContract) { granted ->
        hasHealthConnectPermissions = granted.containsAll(com.example.service.HealthConnectManager.permissions)
        if (hasHealthConnectPermissions) {
            Toast.makeText(context, "Health Connect permissions granted!", Toast.LENGTH_SHORT).show()
        } else {
            // Instead of a cold toast, automatically trigger the diagnostic dialog to help the user
            showHealthConnectDialog = true
        }
    }

    // Refresh Health Connect permissions status
    LaunchedEffect(isHealthConnectAvailable) {
        if (isHealthConnectAvailable) {
            hasHealthConnectPermissions = com.example.service.HealthConnectManager.hasPermissions(context)
        }
    }

    // Slide feedback states relative to current session's original screen events
    var feedbackBedtimeOffsetMinutes by remember { mutableStateOf(0f) } // -120 to +120
    var feedbackWakeOffsetMinutes by remember { mutableStateOf(0f) } // -120 to +120
    
    // Reset sliders when raw session switches
    LaunchedEffect(latestSession?.id) {
        feedbackBedtimeOffsetMinutes = 0f
        feedbackWakeOffsetMinutes = 0f
    }

    var showOnboarding by remember { mutableStateOf(!prefs.getBoolean("has_completed_onboarding", false)) }

    val snackbarHostState = remember { SnackbarHostState() }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SpaceBgStart, SpaceBgEnd))),
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Nightlight,
                            contentDescription = "Sleep Tracker Icon",
                            tint = AccentGold,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "SomnoDetect",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            fontFamily = FontFamily.SansSerif
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = Color.White
                ),
                actions = {
                    IconButton(
                        onClick = { isSettingsOpen = !isSettingsOpen },
                        modifier = Modifier.testTag("settings_button")
                    ) {
                        Icon(
                            imageVector = if (isSettingsOpen) Icons.Rounded.Close else Icons.Rounded.Settings,
                            contentDescription = "Toggle Settings Menu",
                            tint = Color.White
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (isSettingsOpen) {
            SettingsScreen(
                viewModel = viewModel,
                onClose = { isSettingsOpen = false },
                onOpenDeveloperConsole = {
                    isSettingsOpen = false
                    isDeveloperSettingsOpen = true
                },
                modifier = Modifier.padding(innerPadding)
            )
        } else if (isDeveloperSettingsOpen) {
            DeveloperSettingsScreen(
                viewModel = viewModel,
                onClose = {
                    isDeveloperSettingsOpen = false
                    isSettingsOpen = true
                },
                modifier = Modifier.padding(innerPadding)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                val tabActiveBrush = Brush.linearGradient(listOf(NebulaTeal, SoftPurple))
                val tabInactiveBrush = androidx.compose.ui.graphics.SolidColor(Color.Transparent)

                // Pin the premium Tab selector on top!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardIndigo.copy(alpha = 0.5f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (activeTab == 0) tabActiveBrush else tabInactiveBrush)
                            .clickable { activeTab = 0 }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
                                contentDescription = null,
                                tint = if (activeTab == 0) Color.White else Color.LightGray,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Sleep Hub",
                                color = if (activeTab == 0) Color.White else Color.LightGray,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (activeTab == 1) tabActiveBrush else tabInactiveBrush)
                            .clickable { activeTab = 1 }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Insights,
                                contentDescription = null,
                                tint = if (activeTab == 1) Color.White else Color.LightGray,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Sleep Statistics",
                                color = if (activeTab == 1) Color.White else Color.LightGray,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (activeTab == 0) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
            // Section 2: Celestial Clock & AI Sleep Estimate Dial
            item {
                SleepEstimateDial(
                    latestSession = latestSession,
                    targetHours = sleepTargetHoursState,
                    minSleep = minSleepHoursState,
                    sessions = sessions
                )
            }

            // Section 2.5: Weekly Visual Sleep Analytical Chart
            item {
                WeeklySleepBarChart(
                    sessions = sessions,
                    targetHours = sleepTargetHoursState
                )
            }

            // Section 3: Ground-Truth Corrections Dashboard (Local ML Feedback Loop)
            item {
                FeedbackLoopCard(
                    latestSession = latestSession,
                    weights = weights,
                    feedbackBedtimeOffsetMinutes = feedbackBedtimeOffsetMinutes,
                    feedbackWakeOffsetMinutes = feedbackWakeOffsetMinutes,
                    onBedtimeOffsetChange = { feedbackBedtimeOffsetMinutes = it },
                    onWakeOffsetChange = { feedbackWakeOffsetMinutes = it },
                    onSubmitCorrection = { actualBed, actualWake ->
                        if (actualWake <= actualBed) {
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar("Invalid range: Wake Time must be after Bedtime.")
                            }
                        } else {
                            latestSession?.let { session ->
                                viewModel.submitCorrectionByTimestamp(session.id, actualBed, actualWake)
                            }
                        }
                    }
                )
            }

            // Section 6: Previous Records
            item {
                SectionHeader(title = "Historical Sleep Analyses", icon = Icons.Rounded.History)
            }

            if (sessions.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardIndigo.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(24.dp)
                                .fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddAlert,
                                contentDescription = "No Sleep Logged",
                                tint = Color.Gray,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                "No Sleep Sessions Detected Yet",
                                color = Color.LightGray,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Locked events under 5 mins are ignored. Lock the screen or use the Simulation Console below to log a session instantly!",
                                color = Color.Gray,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            } else {
                items(sessions) { session ->
                    SleepRowCard(session)
                }
            }

            // Local Data Security & Encryption Footer
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp, horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EnhancedEncryption,
                        contentDescription = "Security Shield",
                        tint = Color.LightGray.copy(alpha = 0.5f),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Your data is locally encrypted and securely synced only with Health Connect.",
                        color = Color.LightGray.copy(alpha = 0.6f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "SomnoDetect's neural engine processes directly on-device without phoning home.",
                        color = Color.LightGray.copy(alpha = 0.4f),
                        fontSize = 9.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        } else {
            SleepStatisticsView(
                sessions = sessions,
                targetHours = sleepTargetHoursState,
                modifier = Modifier.weight(1f)
            )
        }
        }
        }

        // Battery Optimization Exemption AlertDialog
        if (showBatteryOptimizationDialog) {
            AlertDialog(
                onDismissRequest = { showBatteryOptimizationDialog = false },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.BatteryAlert,
                            contentDescription = "Battery Optimization Warning",
                            tint = AccentGold,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Exempt Battery Savings",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                text = {
                    Text(
                        text = "SomnoDetect requires background processing permission to estimate overnight sleep cycles accurately.\n\nPlease exempt our app from background battery optimizations so Android doesn't suspend tracking listeners.\n\nNote: If using a Samsung (One UI) device, it is highly recommended to set this app's battery usage permission to 'Unrestricted' under system settings so Samsung's background managers do not sleep the app.",
                        color = Color.LightGray,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showBatteryOptimizationDialog = false
                            try {
                                val intent = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = android.net.Uri.parse("package:${context.packageName}")
                                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                try {
                                    val intent = android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                } catch (anfe: Exception) {
                                    android.util.Log.e("SomnoDetect", "Failed to launch battery settings intent", anfe)
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentGold,
                            contentColor = Color(0xFF131A26)
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Grant Exemption", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showBatteryOptimizationDialog = false }) {
                        Text("Maybe Later", color = Color.Gray)
                    }
                },
                containerColor = CardIndigo,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.testTag("battery_optimization_dialog")
            )
        }

        // Health Connection Guide Dialog
        if (showHealthConnectDialog) {
            AlertDialog(
                onDismissRequest = { showHealthConnectDialog = false },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = "Health Connect Sync",
                            tint = SoftPurple,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Health Connection Guide",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "To synchronize sleep records with Health Connect, you might need to enable authorizations in system settings:",
                            color = Color.LightGray,
                             fontSize = 13.sp,
                             lineHeight = 18.sp
                        )
                        Divider(color = Color.White.copy(alpha = 0.08f))
                        Text(
                            text = "1. Open Android Settings and search for \"Health Connect\".",
                            color = Color.LightGray,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                        Text(
                            text = "2. Go to \"App permissions\" -> \"SomnoDetect\".",
                            color = Color.LightGray,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                        Text(
                            text = "3. Turn ON permission toggles to allow saving sleep records.",
                            color = Color.LightGray,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                        Text(
                            text = "Note: Emulators occasionally require downloading the \"Health Connect\" app from the Google Play Store first to activate background synchers.",
                            color = Color.Gray,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showHealthConnectDialog = false
                            try {
                                val intent = android.content.Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").apply {
                                    putExtra(android.content.Intent.EXTRA_PACKAGE_NAME, context.packageName)
                                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                try {
                                    val intent = android.content.Intent(android.provider.Settings.ACTION_SETTINGS).apply {
                                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                } catch (ex: Exception) {
                                    android.util.Log.e("SomnoDetect", "Failed to launch settings", ex)
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SoftPurple,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Open Health Settings", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showHealthConnectDialog = false }) {
                        Text("Dismiss", color = Color.Gray)
                    }
                },
                containerColor = CardIndigo,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.testTag("health_connect_diagnostic_dialog")
            )
        }

        if (showOnboarding) {
            OnboardingDialog(
                onComplete = { age, minSleep, targetSleep, bedHour, wakeHour ->
                    prefs.edit().apply {
                        putBoolean("has_completed_onboarding", true)
                        putInt("user_age", age)
                        putFloat("minimum_sleep_hours", minSleep)
                        putFloat("sleep_duration_target_hours", targetSleep)
                        putFloat("usual_bedtime_hour", bedHour)
                        putFloat("usual_wake_hour", wakeHour)
                        apply()
                    }
                    showOnboarding = false
                }
            )
        }
    }
}

@Composable
fun OnboardingDialog(onComplete: (Int, Float, Float, Float, Float) -> Unit) {
    var age by remember { mutableStateOf(30f) }
    var minSleep by remember { mutableStateOf(6f) }
    var targetSleep by remember { mutableStateOf(8f) }
    var bedHour by remember { mutableStateOf(23f) } // 11 PM
    var bedMinute by remember { mutableStateOf(0f) }
    var wakeHour by remember { mutableStateOf(7f) } // 7 AM
    var wakeMinute by remember { mutableStateOf(0f) }
    
    var currentStep by remember { mutableStateOf(1) }
    val context = LocalContext.current

    // Auto-calculate target sleep based on age
    LaunchedEffect(age) {
        targetSleep = when {
            age < 18 -> 9f
            age > 64 -> 7.5f
            else -> 8f
        }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = { /* Must complete to dismiss */ },
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CardIndigo),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp).animateContentSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.Face,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    "Welcome to SomnoDetect",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    "Let's calibrate your intelligence engine.",
                    color = Color.Gray,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp, bottom = 24.dp)
                )

                Box(
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 420.dp),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = currentStep == 1,
                        enter = fadeIn() + slideInHorizontally(initialOffsetX = { -it }),
                        exit = fadeOut() + slideOutHorizontally(targetOffsetX = { -it })
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("What is your age?", color = Color.White, fontWeight = FontWeight.Bold)
                            Text("${age.toInt()} years old", color = AccentGold, fontSize = 24.sp, fontWeight = FontWeight.Black)
                            Text(
                                "Target sleep calculated: ${targetSleep}h",
                                color = Color.Gray,
                                fontSize = 12.sp,
                            )
                            Slider(
                                value = age,
                                onValueChange = { age = it },
                                valueRange = 10f..100f,
                                colors = SliderDefaults.colors(thumbColor = AccentGold, activeTrackColor = AccentGold)
                            )

                            Spacer(modifier = Modifier.height(24.dp))

                            Text("What is the minimum amount of sleep you typically get a night (excluding rare occasions and naps)?", 
                                color = Color.White, 
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "To deliver maximum tracking accuracy, SomnoDetect optimizes its analysis around your core overnight sleep cycles, omitting daytime naps.",
                                color = Color.Gray,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            
                            Text("${String.format(java.util.Locale.getDefault(), "%.1f", minSleep)} hours", color = NebulaTeal, fontSize = 24.sp, fontWeight = FontWeight.Black)
                            Slider(
                                value = minSleep,
                                onValueChange = { minSleep = it },
                                valueRange = 2f..10f,
                                colors = SliderDefaults.colors(thumbColor = NebulaTeal, activeTrackColor = NebulaTeal)
                            )

                            Spacer(modifier = Modifier.height(32.dp))

                            Button(
                                onClick = { currentStep = 2 },
                                colors = ButtonDefaults.buttonColors(containerColor = SoftPurple, contentColor = Color.White),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Text("NEXT", fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            }
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = currentStep == 2,
                        enter = fadeIn() + slideInHorizontally(initialOffsetX = { it }),
                        exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it })
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("Typical Bedtime", color = Color.White, fontWeight = FontWeight.Bold)
                            Text("Used to prevent the app from tracking daytime idleness.", color = Color.Gray, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 12.dp))
                            
                            val bedTimeString = String.format(Locale.getDefault(), "%02d:%02d", bedHour.toInt(), bedMinute.toInt())
                            Button(
                                onClick = { 
                                    android.app.TimePickerDialog(
                                        context,
                                        { _, hourOfDay, minute ->
                                            bedHour = hourOfDay.toFloat()
                                            bedMinute = minute.toFloat()
                                        },
                                        bedHour.toInt(),
                                        bedMinute.toInt(),
                                        false
                                    ).show()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                                border = androidx.compose.foundation.BorderStroke(1.dp, StellarCyan),
                                modifier = Modifier.fillMaxWidth(0.8f)
                            ) {
                                Text(bedTimeString, color = StellarCyan, fontSize = 24.sp, fontWeight = FontWeight.Black)
                            }

                            Spacer(modifier = Modifier.height(24.dp))

                            Text("Typical Wake Time", color = Color.White, fontWeight = FontWeight.Bold)
                            Text("Sets the morning boundary for sleep analytics.", color = Color.Gray, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 12.dp))

                            val wakeTimeString = String.format(Locale.getDefault(), "%02d:%02d", wakeHour.toInt(), wakeMinute.toInt())
                            Button(
                                onClick = { 
                                    android.app.TimePickerDialog(
                                        context,
                                        android.R.style.Theme_DeviceDefault_Dialog,
                                        { _, hourOfDay, minute ->
                                            wakeHour = hourOfDay.toFloat()
                                            wakeMinute = minute.toFloat()
                                        },
                                        wakeHour.toInt(),
                                        wakeMinute.toInt(),
                                        false
                                    ).show()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                                border = androidx.compose.foundation.BorderStroke(1.dp, StellarCyan),
                                modifier = Modifier.fillMaxWidth(0.8f)
                            ) {
                                Text(wakeTimeString, color = StellarCyan, fontSize = 24.sp, fontWeight = FontWeight.Black)
                            }

                            Spacer(modifier = Modifier.height(32.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(onClick = { currentStep = 1 }) {
                                    Text("BACK", color = Color.Gray)
                                }
                                Button(
                                    onClick = { 
                                        val finalBedHour = bedHour + (bedMinute / 60f)
                                        val finalWakeHour = wakeHour + (wakeMinute / 60f)
                                        onComplete(age.toInt(), minSleep, targetSleep, finalBedHour, finalWakeHour) 
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = SoftPurple, contentColor = Color.White),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .padding(start = 8.dp)
                                ) {
                                    Text("START", fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HealthConnectSyncCard(
    isAvailable: Boolean,
    hasPermissions: Boolean,
    onRequestPermissions: () -> Unit,
    onSyncLatest: () -> Unit,
    latestSession: SleepSession?
) {
    var isExpanded by remember { mutableStateOf(!hasPermissions) }
    
    // Automatically recompute if permissions change
    LaunchedEffect(hasPermissions) {
        if (hasPermissions) isExpanded = false
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = CardIndigo),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("health_connect_sync_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = if (hasPermissions) Color.Green else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "HEALTH CONNECT SYNC",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.0.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    val badgeText = when {
                        !isAvailable -> "Unsupported"
                        hasPermissions -> "Connected"
                        else -> "Action Required"
                    }
                    val badgeColor = when {
                        !isAvailable -> Color.Gray
                        hasPermissions -> Color.Green
                        else -> AccentGold
                    }
    
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColor.copy(alpha = 0.15f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = badgeText.uppercase(Locale.getDefault()),
                            color = badgeColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (hasPermissions) {
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = { isExpanded = !isExpanded },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Toggle",
                                tint = Color.Gray
                            )
                        }
                    }
                }
            }

            if (isExpanded) {
                Spacer(modifier = Modifier.height(10.dp))
    
                Text(
                    text = "Securely save and synchronize estimated sleep intervals directly to your centralized on-device Android healthcare data hub.",
                    color = Color.LightGray,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
    
                Spacer(modifier = Modifier.height(14.dp))
    
                if (!isAvailable) {
                    Text(
                        text = "Health Connect app is not installed or available on this Android device. Please install Google Health Connect from Play Store to sync.",
                        color = Color.Gray,
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    )
                } else if (!hasPermissions) {
                    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    val isPressed by interactionSource.collectIsPressedAsState()
                    val scale by androidx.compose.animation.core.animateFloatAsState(targetValue = if (isPressed) 0.95f else 1f)
                    
                    Button(
                        onClick = onRequestPermissions,
                        interactionSource = interactionSource,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = Color(0xFF1E1B4B)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .scale(scale)
                            .fillMaxWidth()
                            .height(40.dp)
                    ) {
                        Icon(imageVector = Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Enable Health Connect Sync", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                } else {
                    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    val isPressed by interactionSource.collectIsPressedAsState()
                    val scale by androidx.compose.animation.core.animateFloatAsState(targetValue = if (isPressed) 0.95f else 1f)

                    Button(
                        onClick = onSyncLatest,
                        enabled = latestSession != null,
                        interactionSource = interactionSource,
                        colors = ButtonDefaults.buttonColors(containerColor = NebulaTeal, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .scale(scale)
                            .fillMaxWidth()
                            .height(40.dp)
                            .testTag("sync_latest_sleep_button")
                    ) {
                        Icon(imageVector = Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sync Latest Sleep to Health Hub", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun BatteryEfficientDiagnosticCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF131A26)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, NebulaTeal.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier
                .padding(12.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.ElectricBolt,
                contentDescription = "Battery efficient tag",
                tint = NebulaTeal,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "Ultra-Low Battery Diagnostic Mode Active",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Text(
                    text = "Passive screen trigger listening. Continuous sensor polling is DISABLED. Raw diagnostics run for exactly 10s post lock before automatic unregistration.",
                    color = Color.LightGray,
                    fontSize = 11.sp,
                    lineHeight = 14.sp
                )
            }
        }
    }
}

@Composable
fun SleepEstimateDial(
    latestSession: SleepSession?,
    targetHours: Float,
    minSleep: Float,
    sessions: List<SleepSession>
) {
    val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition()
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1.0f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(1500, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        )
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = CardIndigo),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sleep_estimate_dial_card")
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "LATEST COGNITIVE SLEEP ESTIMATE",
                color = NebulaTeal,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
            
            Spacer(modifier = Modifier.height(16.dp))

            if (latestSession == null) {
                Text(
                    text = "-- hr -- min",
                    color = Color.White,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "No sleep recorded yet. Simulate an overnight event or lock the screen.",
                    color = Color.Gray,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp)
                )
            } else {
                val durMin = if (latestSession.isCorrected) latestSession.actualDurationMinutes else latestSession.estimatedDurationMinutes
                val hours = (durMin ?: 0) / 60
                val mins = (durMin ?: 0) % 60
                val actualHours = (durMin ?: 0) / 60f

                val isOptimal = actualHours >= minSleep
                val recoveryColor = if (isOptimal) AccentGold else Color(0xFFFF5252) // Emerald/Gold vs Neon Amber/Red

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.8f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(recoveryColor.copy(alpha = 0.1f * pulseAlpha))
                        .border(1.dp, recoveryColor.copy(alpha = 0.3f * pulseAlpha), RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${hours}h ${mins}m",
                            color = Color.White,
                            fontSize = 38.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            style = androidx.compose.ui.text.TextStyle(
                                shadow = androidx.compose.ui.graphics.Shadow(
                                    color = recoveryColor.copy(alpha = 0.6f * pulseAlpha),
                                    offset = androidx.compose.ui.geometry.Offset(0f, 0f),
                                    blurRadius = 15f
                                )
                            )
                        )
                        
                        Spacer(modifier = Modifier.height(4.dp))
                        
                        Text(
                            text = if (isOptimal) "✓ OPTIMAL RECOVERY" else "⚠ INSUFFICIENT RECOVERY",
                            color = recoveryColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = if (latestSession.isCorrected) "✎ User Adjusted & Refined" else "✦ Machine Learning Estimated",
                    color = if (latestSession.isCorrected) AccentGold else StellarCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )

                // Linear Recovery Progress Gauge
                val recoveryPercent = if (targetHours > 0f) ((actualHours / targetHours) * 100).roundToInt().coerceAtMost(100) else 0
                
                Spacer(modifier = Modifier.height(16.dp))
                
                Row(
                    modifier = Modifier.fillMaxWidth(0.9f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Sleep Target Recovery",
                        color = Color.LightGray,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "$recoveryPercent%",
                        color = recoveryColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                
                Spacer(modifier = Modifier.height(6.dp))
                
                LinearProgressIndicator(
                    progress = { (actualHours / targetHours).coerceIn(0.0f, 1.0f) },
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = recoveryColor,
                    trackColor = Color.White.copy(alpha = 0.1f)
                )

                // Weekly Sleep Debt & Celestial Health Status Badge
                val sessionCount = sessions.size
                if (sessionCount > 0) {
                    val totalActualHours = sessions.sumOf {
                        val m = if (it.isCorrected) it.actualDurationMinutes else it.estimatedDurationMinutes
                        m ?: 0
                    } / 60f
                    val idealHours = targetHours * sessionCount
                    val debt = idealHours - totalActualHours

                    val debtText = if (debt > 0f) {
                        String.format(Locale.getDefault(), "Weekly Sleep Debt: +%.1f hrs", debt)
                    } else {
                        String.format(Locale.getDefault(), "Weekly Sleep Surplus: %.1f hrs", -debt)
                    }
                    val badgeColor = if (debt > 0f) SoftPurple else StellarCyan

                    Spacer(modifier = Modifier.height(14.dp))

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(badgeColor.copy(alpha = 0.12f))
                            .border(1.dp, badgeColor.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.BarChart,
                                contentDescription = null,
                                tint = badgeColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "$debtText (Goal: ${String.format(Locale.getDefault(), "%.1f", targetHours)}h/day)",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Divider(color = Color.White.copy(alpha = 0.1f))

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    SleepTimeSubCard(
                        title = "Went To Bed",
                        time = formatTime(if (latestSession.isCorrected) latestSession.actualBedtime else latestSession.estimatedBedtime),
                        subtext = "Lock: ${formatTime(latestSession.screenOffTime)}",
                        icon = Icons.Rounded.Nightlight,
                        iconColor = AccentGold
                    )
                    
                    SleepTimeSubCard(
                        title = "Woke Up",
                        time = formatTime(if (latestSession.isCorrected) latestSession.actualWakeTime else latestSession.estimatedWakeTime),
                        subtext = "Unlock: ${formatTime(latestSession.screenOnTime)}",
                        icon = Icons.Rounded.WbSunny,
                        iconColor = StellarCyan
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Divider(color = Color.White.copy(alpha = 0.1f))

                Spacer(modifier = Modifier.height(12.dp))

                // Sensors stats badge row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    SensorTelemetryBadge(
                        label = "Light level",
                        value = "${String.format(Locale.getDefault(), "%.2f", latestSession.ambientLight)} lx",
                        icon = Icons.Rounded.LightMode,
                        tint = SoftPurple
                    )
                    SensorTelemetryBadge(
                        label = "Accelerometer delta",
                        value = "${String.format(Locale.getDefault(), "%.3f", latestSession.deviceMovement)} m/s²",
                        icon = Icons.Rounded.DirectionsRun,
                        tint = NebulaTeal
                    )
                }
            }
        }
    }
}

@Composable
fun SleepTimeSubCard(
    title: String,
    time: String,
    subtext: String,
    icon: ImageVector,
    iconColor: Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(title, color = Color.LightGray, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
        Text(time, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
        Text(subtext, color = Color.Gray, fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
fun SensorTelemetryBadge(
    label: String,
    value: String,
    icon: ImageVector,
    tint: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .padding(vertical = 6.dp, horizontal = 10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Column {
            Text(label, color = Color.Gray, fontSize = 9.sp)
            Text(value, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
fun FeedbackLoopCard(
    latestSession: SleepSession?,
    weights: ModelWeights?,
    feedbackBedtimeOffsetMinutes: Float,
    feedbackWakeOffsetMinutes: Float,
    onBedtimeOffsetChange: (Float) -> Unit,
    onWakeOffsetChange: (Float) -> Unit,
    onSubmitCorrection: (Long, Long) -> Unit
) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = CardIndigo),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("feedback_loop_card")
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "TUNE YOUR INTELLIGENT SLEEP ENGINE",
                    color = AccentGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.0.sp
                )
                Icon(
                    imageVector = Icons.Rounded.EditCalendar,
                    contentDescription = "Fine-tune sleep preferences",
                    tint = AccentGold,
                    modifier = Modifier.size(18.dp)
                )
            }
            
            Spacer(modifier = Modifier.height(10.dp))
            
            Text(
                text = "Adjust estimated sleep times to train your personal neural model. The engine adapts instantly to match your unique circadian rhythm.",
                color = Color.LightGray,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (latestSession == null) {
                Text(
                    "Let's capture your first sleep cycle! Your smart sleep assistant will adapt to your personal body rhythm after your first recorded night.",
                    color = Color.Gray,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                val computedActualBedtime = latestSession.estimatedBedtime + (feedbackBedtimeOffsetMinutes * 60 * 1000).toLong()
                val computedActualWakeTime = latestSession.estimatedWakeTime + (feedbackWakeOffsetMinutes * 60 * 1000).toLong()

                // Bedtime correction
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Actual Bedtime", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("Slide or tap clock to edit precisely", color = Color.Gray, fontSize = 10.sp)
                        }
                        
                        // Precise time select button
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(AccentGold.copy(alpha = 0.12f))
                                .border(1.dp, AccentGold.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                                .clickable {
                                    val calendar = java.util.Calendar.getInstance().apply { timeInMillis = computedActualBedtime }
                                    val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
                                    val minute = calendar.get(java.util.Calendar.MINUTE)
                                    android.app.TimePickerDialog(
                                        context,
                                        { _, h, m ->
                                            val targetCal = java.util.Calendar.getInstance().apply {
                                                timeInMillis = latestSession.estimatedBedtime
                                                set(java.util.Calendar.HOUR_OF_DAY, h)
                                                set(java.util.Calendar.MINUTE, m)
                                                if (timeInMillis - latestSession.estimatedBedtime > 12 * 60 * 60 * 1000L) {
                                                    add(java.util.Calendar.DAY_OF_YEAR, -1)
                                                } else if (latestSession.estimatedBedtime - timeInMillis > 12 * 60 * 60 * 1000L) {
                                                    add(java.util.Calendar.DAY_OF_YEAR, 1)
                                                }
                                            }
                                            val diffMinutes = (targetCal.timeInMillis - latestSession.estimatedBedtime) / (60 * 1000f)
                                            onBedtimeOffsetChange(diffMinutes.coerceIn(-180f, 180f))
                                        },
                                        hour,
                                        minute,
                                        false
                                    ).show()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(imageVector = Icons.Rounded.Schedule, contentDescription = "Edit Time Precisely", tint = AccentGold, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = formatTime(computedActualBedtime),
                                color = AccentGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    Slider(
                        value = feedbackBedtimeOffsetMinutes,
                        onValueChange = onBedtimeOffsetChange,
                        valueRange = -180f..180f,
                        colors = SliderDefaults.colors(
                            thumbColor = AccentGold,
                            activeTrackColor = AccentGold,
                            inactiveTrackColor = Color.White.copy(alpha = 0.1f)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("feedback_bedtime_slider")
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Wakeup correction
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Actual Wake Up", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("Slide or tap clock to edit precisely", color = Color.Gray, fontSize = 10.sp)
                        }
                        
                        // Precise time select button
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(NebulaTeal.copy(alpha = 0.12f))
                                .border(1.dp, NebulaTeal.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                                .clickable {
                                    val calendar = java.util.Calendar.getInstance().apply { timeInMillis = computedActualWakeTime }
                                    val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
                                    val minute = calendar.get(java.util.Calendar.MINUTE)
                                    android.app.TimePickerDialog(
                                        context,
                                        { _, h, m ->
                                            val targetCal = java.util.Calendar.getInstance().apply {
                                                timeInMillis = latestSession.estimatedWakeTime
                                                set(java.util.Calendar.HOUR_OF_DAY, h)
                                                set(java.util.Calendar.MINUTE, m)
                                                if (timeInMillis - latestSession.estimatedWakeTime > 12 * 60 * 60 * 1000L) {
                                                    add(java.util.Calendar.DAY_OF_YEAR, -1)
                                                } else if (latestSession.estimatedWakeTime - timeInMillis > 12 * 60 * 60 * 1000L) {
                                                    add(java.util.Calendar.DAY_OF_YEAR, 1)
                                                }
                                            }
                                            val diffMinutes = (targetCal.timeInMillis - latestSession.estimatedWakeTime) / (60 * 1000f)
                                            onWakeOffsetChange(diffMinutes.coerceIn(-180f, 180f))
                                        },
                                        hour,
                                        minute,
                                        false
                                    ).show()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(imageVector = Icons.Rounded.Schedule, contentDescription = "Edit Time Precisely", tint = NebulaTeal, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = formatTime(computedActualWakeTime),
                                color = NebulaTeal,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    Slider(
                        value = feedbackWakeOffsetMinutes,
                        onValueChange = onWakeOffsetChange,
                        valueRange = -180f..180f,
                        colors = SliderDefaults.colors(
                            thumbColor = NebulaTeal,
                            activeTrackColor = NebulaTeal,
                            inactiveTrackColor = Color.White.copy(alpha = 0.1f)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("feedback_wake_slider")
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val isPressed by interactionSource.collectIsPressedAsState()
                val scale by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (isPressed) 0.95f else 1f,
                    animationSpec = androidx.compose.animation.core.spring(
                        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessLow
                    )
                )
                val elevation by androidx.compose.animation.core.animateDpAsState(
                    targetValue = if (isPressed) 2.dp else 8.dp,
                    animationSpec = androidx.compose.animation.core.spring(
                        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessLow
                    )
                )

                Button(
                    onClick = { onSubmitCorrection(computedActualBedtime, computedActualWakeTime) },
                    interactionSource = interactionSource,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    shape = androidx.compose.foundation.shape.CircleShape,
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                    modifier = Modifier
                        .scale(scale)
                        .fillMaxWidth()
                        .height(52.dp)
                        .shadow(elevation, androidx.compose.foundation.shape.CircleShape)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.linearGradient(colors = listOf(NebulaTeal, SoftPurple)))
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(imageVector = Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Save Adjustments & Tune Engine",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color.White,
                                style = androidx.compose.ui.text.TextStyle(
                                    shadow = androidx.compose.ui.graphics.Shadow(
                                        color = Color.Black.copy(alpha = 0.4f),
                                        offset = androidx.compose.ui.geometry.Offset(0f, 2f),
                                        blurRadius = 4f
                                    )
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (weights != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(StellarCyan.copy(alpha = 0.08f))
                            .border(1.dp, StellarCyan.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            text = "Smart Sleeping Engine Adaptability: Personal preferences refined ${weights.updateCount} times.",
                            color = StellarCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().testTag("feedback_auto_update_count")
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NeuralWeightsConfiguratorCard(
    weights: ModelWeights,
    onResetWeights: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardIndigo),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ON-DEVICE NEURAL PARAMETER MONITOR",
                    color = SoftPurple,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.0.sp
                )
                IconButton(
                    onClick = onResetWeights,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SettingsBackupRestore,
                        contentDescription = "Reset parameters to default",
                        tint = Color.Gray,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            
            Text(
                text = "These weight parameters are computed entirely within your device SQLite sandbox. Gradient optimization adapts these live indices based on sleep offsets.",
                color = Color.Gray,
                fontSize = 10.sp,
                modifier = Modifier.padding(vertical = 6.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Value parameters listing row
            WeightIndicatorItem(
                name = "Bias Base delay (minutes)",
                value = "${String.format(Locale.getDefault(), "%.2f", weights.baseDelayMinutes)} min",
                desc = "Est. default fall-asleep delay post lock",
                color = AccentGold
            )
            WeightIndicatorItem(
                name = "Ambient light sensitivity (lux weight)",
                value = "${String.format(Locale.getDefault(), "%.3f", weights.weightLight)}x",
                desc = "Sleep offset penalty per unit of room light",
                color = SoftPurple
            )
            WeightIndicatorItem(
                name = "Accelerometer movement sensitivity",
                value = "${String.format(Locale.getDefault(), "%.3f", weights.weightMotion)}x",
                desc = "Sleep offset penalty per tactile motion activity",
                color = NebulaTeal
            )
            WeightIndicatorItem(
                name = "Personal correction bias offset",
                value = "${String.format(Locale.getDefault(), "%.2f", weights.userPersonalOffset)} min",
                desc = "Tuned systemic error offset calculated from history",
                color = StellarCyan
            )
        }
    }
}

@Composable
fun WeightIndicatorItem(
    name: String,
    value: String,
    desc: String,
    color: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(desc, color = Color.LightGray.copy(alpha = 0.6f), fontSize = 10.sp)
            }
            Text(
                text = value,
                color = color,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(start = 12.dp)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Divider(color = Color.White.copy(alpha = 0.04f))
    }
}

@Composable
fun SimulatorConsoleCard(
    onSimulateSession: (Int, Float, Float, Float) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var sleepHourOffset by remember { mutableStateOf(8f) } // default 8 hours ago
    var durationVal by remember { mutableStateOf(7.5f) } // default 7.5 hrs sleep
    var lightVal by remember { mutableStateOf(1.8f) } // 1.8 lux
    var motionVal by remember { mutableStateOf(0.15f) } // motion

    Card(
        colors = CardDefaults.cardColors(containerColor = CardIndigo.copy(alpha = 0.9f)),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SoftPurple.copy(alpha = 0.3f), RoundedCornerShape(20.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Smartphone,
                        contentDescription = null,
                        tint = SoftPurple,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "SLEEP EMULATOR CONSOLE",
                        color = SoftPurple,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.0.sp
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = Color.LightGray
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    Text(
                        text = "Because sleep detection requires locking the screen overnight, use these parameters to instantly trigger screen on/off intervals, light, and accelerometer data to test AI estimation.",
                        color = Color.LightGray,
                        fontSize = 10.sp,
                        lineHeight = 14.sp
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // Bedtime parameter slider
                    Text(
                        text = "Bedtime elapsed lock hours ago: ${sleepHourOffset.roundToInt()} hrs",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Slider(
                        value = sleepHourOffset,
                        onValueChange = { sleepHourOffset = it },
                        valueRange = 1f..18f,
                        colors = SliderDefaults.colors(thumbColor = SoftPurple, activeTrackColor = SoftPurple)
                    )

                    // Sleep length parameter slider
                    Text(
                        text = "Sensors off-to-on elapsed interval: ${String.format(Locale.getDefault(), "%.1f", durationVal)} hrs",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Slider(
                        value = durationVal,
                        onValueChange = { durationVal = it },
                        valueRange = 2f..12f,
                        colors = SliderDefaults.colors(thumbColor = SoftPurple, activeTrackColor = SoftPurple)
                    )

                    // Room Light slider
                    Text(
                        text = "Initial Ambient light: ${String.format(Locale.getDefault(), "%.2f", lightVal)} lx",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Slider(
                        value = lightVal,
                        onValueChange = { lightVal = it },
                        valueRange = 0.0f..40f,
                        colors = SliderDefaults.colors(thumbColor = SoftPurple, activeTrackColor = SoftPurple)
                    )

                    // Accel slider
                    Text(
                        text = "Tactile movement raw diagnostic delta: ${String.format(Locale.getDefault(), "%.4f", motionVal)} m/s²",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Slider(
                        value = motionVal,
                        onValueChange = { motionVal = it },
                        valueRange = 0.01f..2.0f,
                        colors = SliderDefaults.colors(thumbColor = SoftPurple, activeTrackColor = SoftPurple)
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = {
                            onSimulateSession(sleepHourOffset.roundToInt(), durationVal, lightVal, motionVal)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SoftPurple, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("simulate_screen_event_button")
                    ) {
                        Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Inject Simulated Sleep Event", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun SleepRowCard(session: SleepSession) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardIndigo.copy(alpha = 0.7f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sleep_row_card_${session.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (session.isCorrected) Icons.Rounded.CheckCircle else Icons.Rounded.Lightbulb,
                        contentDescription = null,
                        tint = if (session.isCorrected) AccentGold else NebulaTeal,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = formatDate(session.screenOffTime),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                
                // Duration Label
                val durMin = if (session.isCorrected) session.actualDurationMinutes else session.estimatedDurationMinutes
                val hours = (durMin ?: 0) / 60
                val mins = (durMin ?: 0) % 60
                Text(
                    text = "${hours}h ${mins}m",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Bedtime: ${formatTime(if (session.isCorrected) session.actualBedtime else session.estimatedBedtime)}",
                        color = Color.LightGray,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "Wakeup: ${formatTime(if (session.isCorrected) session.actualWakeTime else session.estimatedWakeTime)}",
                        color = Color.LightGray,
                        fontSize = 11.sp
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Light: ${String.format(Locale.getDefault(), "%.1f", session.ambientLight)} lx",
                        color = Color.Gray,
                        fontSize = 10.sp
                    )
                    Text(
                        text = "Move: ${String.format(Locale.getDefault(), "%.3f", session.deviceMovement)} m/s²",
                        color = Color.Gray,
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, icon: ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = NebulaTeal, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title.uppercase(Locale.getDefault()),
            color = Color.LightGray,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.0.sp
        )
    }
}

// Helpers
private fun formatTime(timestamp: Long?): String {
    if (timestamp == null) return "--:--"
    val sdf = SimpleDateFormat("h:mm a", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

private fun formatDate(timestamp: Long): String {
    val sdf = SimpleDateFormat("EEE, MMM dd", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

private fun explainOffset(value: Float): String {
    val valInt = value.toInt()
    return when {
        valInt > 0 -> "+$valInt min"
        valInt < 0 -> "$valInt min"
        else -> "on-time"
    }
}

@Composable
fun WeeklySleepBarChart(
    sessions: List<SleepSession>,
    targetHours: Float,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardIndigo),
        shape = RoundedCornerShape(24.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("weekly_sleep_bar_chart")
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .fillMaxWidth()
        ) {
            Text(
                text = "WEEKLY SLEEP ANALYSIS (LAST 7 SESSIONS)",
                color = SoftPurple,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
            
            Spacer(modifier = Modifier.height(16.dp))

            if (sessions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Insufficient statistics to visualize canvas",
                        color = Color.Gray,
                        fontSize = 12.sp
                    )
                }
            } else {
                // Take up to 7 latest sessions, older first (left to right)
                val last7Sessions = sessions.take(7).reversed()
                val maxHours = 12f // Fixed Y axis max to align nicely

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    last7Sessions.forEach { session ->
                        val durationMin = if (session.isCorrected) {
                            val bed = session.actualBedtime ?: session.estimatedBedtime
                            val wake = session.actualWakeTime ?: session.estimatedWakeTime
                            (wake - bed) / (60 * 1000)
                        } else {
                            (session.estimatedWakeTime - session.estimatedBedtime) / (60 * 1000)
                        }
                        val durationHours = (durationMin / 60f).coerceIn(0f, maxHours)
                        
                        // Percentage height for bar
                        val barHeightPercent = durationHours / maxHours
                        val dayLabel = getDayOfWeekLabel(session.screenOnTime)

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                // Background guide-lines or track
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .width(12.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.04f))
                                )
                                
                                // Glowing styled Bar
                                var visible by remember { mutableStateOf(false) }
                                LaunchedEffect(Unit) {
                                    visible = true
                                }
                                val animatedHeightPercent by animateFloatAsState(
                                    targetValue = if (visible) barHeightPercent else 0f,
                                    animationSpec = tween(800)
                                )

                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight(animatedHeightPercent.coerceIn(0.01f, 1f))
                                        .width(12.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    if (durationHours >= targetHours) NebulaTeal else SoftPurple,
                                                    AccentGold
                                                )
                                            )
                                        )
                                )
                            }
                            
                            Spacer(modifier = Modifier.height(4.dp))
                            
                            // Hours display floating text label
                            Text(
                                text = String.format(Locale.getDefault(), "%.1fh", durationHours),
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            )
                            
                            Spacer(modifier = Modifier.height(2.dp))
                            
                            // Day of the week tag
                            Text(
                                text = dayLabel,
                                color = Color.Gray,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun getDayOfWeekLabel(timestamp: Long): String {
    val date = Date(timestamp)
    val sdf = SimpleDateFormat("EEE", Locale.getDefault())
    return sdf.format(date)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperSettingsScreen(
    viewModel: SleepViewModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val weights by viewModel.modelWeights.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(SpaceBgStart, SpaceBgEnd))),
        containerColor = Color.Transparent,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = "Developer Tools",
                            tint = SoftPurple,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Developer Console",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowBack,
                            contentDescription = "Go back",
                            tint = Color.White
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item {
                BatteryEfficientDiagnosticCard()
            }

            item {
                weights?.let {
                    NeuralWeightsConfiguratorCard(
                        weights = it,
                        onResetWeights = { viewModel.resetModelWeights() }
                    )
                }
            }

            item {
                SimulatorConsoleCard(
                    onSimulateSession = { hoursAgo, duration, light, motion ->
                        viewModel.simulateSleepEvent(hoursAgo, duration, light, motion)
                    }
                )
            }
        }
    }
}

@Composable
fun SleepStatisticsView(
    sessions: List<SleepSession>,
    targetHours: Float,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp, start = 16.dp, end = 16.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardIndigo),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "MY SLEEP WELLNESS MILESTONES",
                        color = NebulaTeal,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    if (sessions.isEmpty()) {
                        Text(
                            "Capture sleep sessions first to unlock your custom sleep stats!",
                            color = Color.Gray,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    } else {
                        // Math processing
                        val totalTracked = sessions.size
                        val avgHours = sessions.map { s ->
                            val b = if (s.isCorrected) s.actualBedtime ?: s.estimatedBedtime else s.estimatedBedtime
                            val w = if (s.isCorrected) s.actualWakeTime ?: s.estimatedWakeTime else s.estimatedWakeTime
                            (w - b) / (60 * 1000f * 60f)
                        }.average().toFloat()

                        val goalAchieved = sessions.filter { s ->
                            val b = if (s.isCorrected) s.actualBedtime ?: s.estimatedBedtime else s.estimatedBedtime
                            val w = if (s.isCorrected) s.actualWakeTime ?: s.estimatedWakeTime else s.estimatedWakeTime
                            val d = (w - b) / (60 * 1000f * 60f)
                            d >= targetHours
                        }.size
                        val satisfactionPercent = if (totalTracked > 0) (goalAchieved.toFloat() / totalTracked * 100f).roundToInt() else 0

                        // Custom Restfulness Score
                        val avgMotion = sessions.map { it.deviceMovement }.average().toFloat()
                        val restfulScore = (100f - (avgMotion * 600f)).coerceIn(40f, 100f).roundToInt()

                        // Render Goal Achievement Gauge
                        Box(
                            modifier = Modifier.size(120.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                progress = { (satisfactionPercent / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxSize(),
                                color = SoftPurple,
                                strokeWidth = 8.dp,
                                trackColor = Color.White.copy(alpha = 0.08f)
                            )
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "$satisfactionPercent%",
                                    color = Color.White,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Goal Met",
                                    color = Color.LightGray,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        // Descriptive feedback
                        Text(
                            text = "You achieved your target sleep goal of ${String.format(Locale.getDefault(), "%.1f", targetHours)} hours on $goalAchieved out of $totalTracked recorded nights. Great job keeping a steady sleep rhythm!",
                            color = Color.LightGray,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(20.dp))
                        Divider(color = Color.White.copy(alpha = 0.08f))
                        Spacer(modifier = Modifier.height(16.dp))

                        // Stats Cards Row 1
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StatsMetricCard(
                                title = "Average Sleep",
                                value = String.format(Locale.getDefault(), "%.1f hrs", avgHours),
                                icon = Icons.Rounded.Timelapse,
                                color = AccentGold,
                                modifier = Modifier.weight(1f)
                            )
                            StatsMetricCard(
                                title = "Restfulness Score",
                                value = "$restfulScore%",
                                icon = Icons.Rounded.Favorite,
                                color = NebulaTeal,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Circadian Anchors Row
                        var avgBedtimeString = "--:--"
                        var avgWakeTimeString = "--:--"
                        val bedCal = java.util.Calendar.getInstance()
                        var bedMinutesSum = 0L
                        var wakeMinutesSum = 0L
                        sessions.forEach { s ->
                            val bed = if (s.isCorrected) s.actualBedtime ?: s.estimatedBedtime else s.estimatedBedtime
                            val wake = if (s.isCorrected) s.actualWakeTime ?: s.estimatedWakeTime else s.estimatedWakeTime

                            bedCal.timeInMillis = bed
                            val bedHour = bedCal.get(java.util.Calendar.HOUR_OF_DAY)
                            val bedMin = bedCal.get(java.util.Calendar.MINUTE)
                            val normalizedBed = if (bedHour >= 18) {
                                (bedHour - 24) * 60 + bedMin
                            } else {
                                bedHour * 60 + bedMin
                            }
                            bedMinutesSum += normalizedBed

                            bedCal.timeInMillis = wake
                            wakeMinutesSum += bedCal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + bedCal.get(java.util.Calendar.MINUTE)
                        }

                        val avgBedMinutes = (bedMinutesSum.toDouble() / sessions.size).roundToInt()
                        val avgWakeMinutes = (wakeMinutesSum.toDouble() / sessions.size).roundToInt()

                        val finalBedMinutes = (avgBedMinutes + 24 * 60) % (24 * 60)
                        val avgBedHour = finalBedMinutes / 60
                        val avgBedMin = finalBedMinutes % 60

                        val avgWakeHour = (avgWakeMinutes / 60) % 24
                        val avgWakeMin = avgWakeMinutes % 60

                        val bedAmPm = if (avgBedHour >= 12) "PM" else "AM"
                        val bedHour12 = if (avgBedHour == 0) 12 else if (avgBedHour > 12) avgBedHour - 12 else avgBedHour
                        avgBedtimeString = String.format(Locale.getDefault(), "%d:%02d %s", bedHour12, avgBedMin, bedAmPm)

                        val wakeAmPm = if (avgWakeHour >= 12) "PM" else "AM"
                        val wakeHour12 = if (avgWakeHour == 0) 12 else if (avgWakeHour > 12) avgWakeHour - 12 else avgWakeHour
                        avgWakeTimeString = String.format(Locale.getDefault(), "%d:%02d %s", wakeHour12, avgWakeMin, wakeAmPm)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StatsMetricCard(
                                title = "Avg Bedtime Anchor",
                                value = avgBedtimeString,
                                icon = Icons.Rounded.Nightlight,
                                color = SoftPurple,
                                modifier = Modifier.weight(1f)
                            )
                            StatsMetricCard(
                                title = "Avg Wakeup Anchor",
                                value = avgWakeTimeString,
                                icon = Icons.Rounded.WbSunny,
                                color = StellarCyan,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        Divider(color = Color.White.copy(alpha = 0.08f))
                        Spacer(modifier = Modifier.height(16.dp))

                        // Sleep Consistency Rating
                        // Calculate variance roughly
                        val variances = sessions.map { s ->
                            val bed = if (s.isCorrected) s.actualBedtime ?: s.estimatedBedtime else s.estimatedBedtime
                            bedCal.timeInMillis = bed
                            val h = bedCal.get(java.util.Calendar.HOUR_OF_DAY)
                            val m = bedCal.get(java.util.Calendar.MINUTE)
                            val norm = if (h >= 18) (h - 24) * 60 + m else h * 60 + m
                            kotlin.math.abs(norm - avgBedMinutes)
                        }
                        val avgSkewMinutes = if (variances.isNotEmpty()) variances.average().toFloat() else 0f
                        val scheduleConsistency = when {
                            avgSkewMinutes <= 45f -> "Excellent (Highly Anchored Rhythm)"
                            avgSkewMinutes <= 90f -> "Fair (Moderate Bedtime Shifts)"
                            else -> "Variable Sleep Schedule"
                        }

                        SettingsCard(
                            title = "Smart Circadian Insights",
                            icon = Icons.Rounded.Stars,
                            iconColor = AccentGold
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    "Sleep Alignment Rhythmic Index: $scheduleConsistency",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (avgSkewMinutes <= 45f) {
                                        "✦ Your body's internal clock is wonderfully synchronized! Going to bed at the same time every night maintains stable energy levels and makes mornings feel effortless."
                                    } else if (avgSkewMinutes <= 90f) {
                                        "✦ Your schedule fluctuates slightly. To feel even more refreshed, try anchoring your sleep window within 30 minutes of $avgBedtimeString, even on weekends."
                                    } else {
                                        "✦ Your sleep times show beautiful variance. Standardizing your lights-out routine close to $avgBedtimeString will help train your biological clock and strengthen deep recovery cycles."
                                    },
                                    color = Color.LightGray,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp
                                )

                                if (avgHours < 6f) {
                                    Text(
                                        text = "✦ Neural Insight: Your recent cycles averaged under 6 hours. Consider adding a 20-minute power nap today to restore cognitive baseline.",
                                        color = AccentGold,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp
                                    )
                                } else if (avgHours > 9f) {
                                    Text(
                                        text = "✦ Neural Insight: High sleep volume detected! You are recovering heavily. Ensure you get daylight exposure early in the day to align your circadian rhythm.",
                                        color = AccentGold,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp
                                    )
                                }

                                if (avgMotion > 0.06f) {
                                    Text(
                                        text = "✦ Biometric Alert: Elevated nocturnal motion detected. Consider cooling your bedroom or reducing late-night caffeine to improve stillness and deep sleep.",
                                        color = NebulaTeal,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp
                                    )
                                } else {
                                    Text(
                                        text = "✦ Biometric Report: Deep REM tranquility achieved. Your overnight stillness levels are optimally low, promoting significant cellular recovery.",
                                        color = StellarCyan,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StatsMetricCard(
    title: String,
    value: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.04f)),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(title, color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif)
        }
    }
}

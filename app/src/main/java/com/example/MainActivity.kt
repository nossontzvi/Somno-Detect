package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import com.example.service.SleepDetectionReceiver
import com.example.ui.SleepDashboardScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.SleepViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Dynamically register our passive, battery-efficient Screen Off/On broadcast listeners asynchronously to prevent blocking the Main thread
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                com.example.service.SleepMonitoringService.startService(this@MainActivity)
                com.example.service.SleepTrackerManager.restoreTrackerState(this@MainActivity)
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Failed to start background services", e)
            }
        }

        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                // Initialize modern StateViewModel through Factory
                val sleepViewModel: SleepViewModel = viewModel(
                    factory = SleepViewModel.Factory(application)
                )
                
                SleepDashboardScreen(
                    viewModel = sleepViewModel,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // We comment this out to support persistent passive screen-off tracking even when the UI task is dismissed.
        // SleepDetectionReceiver.unregister(this)
    }
}


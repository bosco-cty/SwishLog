package com.swishlog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

class MainActivity : ComponentActivity() {
    private val model by viewModels<AppModel> { viewModelFactory { initializer { AppModel(application) } } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.dark(clear), SystemBarStyle.dark(clear))
        setContent {
            SwishTheme {
                val snackbar = remember { SnackbarHostState() }
                LaunchedEffect(model.message) {
                    model.message?.let {
                        snackbar.showSnackbar(it)
                        model.message = null
                    }
                }
                BackHandler(enabled = model.screen != Screen.Home) { model.back() }
                Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { insets ->
                    val area = Modifier.fillMaxSize().padding(insets)
                    when (val screen = model.screen) {
                        Screen.Home -> HomeScreen(model, area)
                        Screen.MarkHoop -> MarkHoopScreen(model, area)
                        Screen.Tracking -> TrackingScreen(model, area)
                        is Screen.Results -> ResultsScreen(model, screen, area)
                        is Screen.Review -> ReviewScreen(model, screen, area)
                    }
                }
            }
        }
    }
}

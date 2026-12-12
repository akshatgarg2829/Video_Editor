package com.clipforge.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import com.clipforge.app.navigation.Navigator
import com.clipforge.app.navigation.Screen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val navigator = remember { Navigator(Screen.Onboarding) }
            BackHandler(enabled = navigator.canGoBack) { navigator.back() }
            App(navigator)
        }
    }
}

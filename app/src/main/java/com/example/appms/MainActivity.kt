package com.example.appms

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.example.appms.ui.AppViewModelFactory
import com.example.appms.ui.navigation.AppNav
import com.example.appms.ui.theme.AppMSTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as AppMSApplication
        val factory = AppViewModelFactory.from(app)
        setContent {
            AppMSTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppNav(auth = app.authRepository, factory = factory)
                }
            }
        }
    }
}

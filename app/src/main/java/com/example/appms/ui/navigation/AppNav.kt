package com.example.appms.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.appms.data.AuthRepository
import com.example.appms.ui.AppViewModelFactory
import com.example.appms.ui.home.DeviceSettingsScreen
import com.example.appms.ui.home.HomeScreen
import com.example.appms.ui.home.HomeViewModel
import com.example.appms.ui.login.LoginScreen
import com.example.appms.ui.login.LoginViewModel

@Composable
fun AppNav(
    auth: AuthRepository,
    factory: AppViewModelFactory
) {
    val start = if (auth.isLoggedIn()) "home" else "login"
    val navController = rememberNavController()
    val activity = LocalContext.current as ComponentActivity

    NavHost(navController = navController, startDestination = start) {
        composable("login") {
            val vm: LoginViewModel = viewModel(factory = factory)
            LoginScreen(
                viewModel = vm,
                onLoggedIn = {
                    navController.navigate("home") {
                        popUpTo("login") { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }
        composable("home") {
            val vm: HomeViewModel = viewModel(
                viewModelStoreOwner = activity,
                factory = factory
            )
            HomeScreen(
                viewModel = vm,
                onOpenDeviceSettings = {
                    navController.navigate("device_settings")
                },
                onLogout = {
                    navController.navigate("login") {
                        popUpTo("home") { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }
        composable("device_settings") {
            val vm: HomeViewModel = viewModel(
                viewModelStoreOwner = activity,
                factory = factory
            )
            DeviceSettingsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }
    }
}

package com.example.appms.ui

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.appms.AppMSApplication
import com.example.appms.data.AuthRepository
import com.example.appms.data.CloudUploadRepository
import com.example.appms.data.PreferencesRepository
import com.example.appms.ui.home.HomeViewModel
import com.example.appms.ui.login.LoginViewModel

class AppViewModelFactory(
    private val application: Application,
    private val auth: AuthRepository,
    private val prefs: PreferencesRepository,
    private val cloud: CloudUploadRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(LoginViewModel::class.java) ->
                LoginViewModel(auth, prefs) as T
            modelClass.isAssignableFrom(HomeViewModel::class.java) ->
                HomeViewModel(application, auth, prefs, cloud) as T
            else -> throw IllegalArgumentException("Unknown ViewModel: ${modelClass.name}")
        }
    }

    companion object {
        fun from(app: AppMSApplication): AppViewModelFactory {
            return AppViewModelFactory(
                app,
                app.authRepository,
                app.preferencesRepository,
                CloudUploadRepository()
            )
        }
    }
}

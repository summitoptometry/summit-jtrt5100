package com.example.appms

import android.app.Application
import com.example.appms.data.AuthRepository
import com.example.appms.data.PreferencesRepository

class AppMSApplication : Application() {
    lateinit var authRepository: AuthRepository
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set

    override fun onCreate() {
        super.onCreate()
        authRepository = AuthRepository(this)
        preferencesRepository = PreferencesRepository(this)
    }
}

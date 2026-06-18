package com.example.appms.device

import androidx.activity.ComponentActivity

interface SerialIo {
    fun connect(activity: ComponentActivity): Boolean
    fun disconnect()
}

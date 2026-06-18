package com.example.appms.device

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Socket

/**
 * 网口经 USB 网卡/路由后在同一网段时，通过 TCP 客户端连接设备或中转服务读取数据。
 */
class TcpConnectionManager(
    private val scope: CoroutineScope,
    private val onBytes: (ByteArray) -> Unit
) {
    private var job: Job? = null
    private var socket: Socket? = null

    fun connect(host: String, port: Int) {
        disconnect()
        val h = host.trim()
        if (h.isEmpty()) return
        job = scope.launch(Dispatchers.IO) {
            try {
                val s = Socket()
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(h, port), 8000)
                socket = s
                val buffer = ByteArray(4096)
                val input = s.getInputStream()
                while (isActive) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    onBytes(buffer.copyOf(n))
                }
            } catch (_: Exception) {
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
                socket = null
            }
        }
    }

    fun disconnect() {
        job?.cancel()
        job = null
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }
}

package com.anandu.motogauge

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Socket
import kotlin.concurrent.thread

/**
 * WiFi transport: same protocol lines as BLE, over TCP to the gauge
 * SoftAP (MotoGauge, 192.168.4.1:8766). Android Auto-like model:
 * BLE handshake/pairing first, WiFi for heavier map/route data,
 * BLE fallback. Transport selectable Auto / Bluetooth / WiFi in app;
 * Auto sends SET|transport=auto over BLE, gauge starts its AP, app
 * joins it and streams route geometry over TCP.
 */
class WifiLink(private val onStatus: (String) -> Unit) {
    @Volatile private var socket: Socket? = null
    @Volatile private var writer: PrintWriter? = null

    fun connect(host: String = "192.168.4.1", port: Int = 8766) {
        thread(name = "wifi-link") {
            try {
                val s = Socket(host, port)
                socket = s
                writer = PrintWriter(s.getOutputStream(), true)
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                while (true) {
                    val line = reader.readLine() ?: break
                    onStatus(line)
                }
            } catch (_: Exception) {
                // BLE remains the fallback transport.
            } finally {
                writer = null; socket = null
            }
        }
    }

    fun send(line: String): Boolean {
        val w = writer ?: return false
        w.println(line)
        return !w.checkError()
    }

    fun disconnect() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null; writer = null
    }

    val connected: Boolean get() = socket?.isConnected == true
}

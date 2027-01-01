package com.anandu.motogauge

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import java.util.ArrayDeque

/**
 * Single BLE connection to the gauge. Owns scanning (when no address is
 * paired yet), GATT connect/reconnect, MTU negotiation, STATUS notifications
 * and a serialised write queue for NAV-char lines.
 *
 * Lines longer than MTU-3 are split into consecutive writes; the firmware
 * reassembles until '\n' (see Protocol.kt).
 *
 * Callers must already hold BLUETOOTH_SCAN / BLUETOOTH_CONNECT (API 31+) or
 * location permission (older); SecurityExceptions are caught and reported
 * through [Listener.onState] instead of crashing.
 */
object BleLink {
    private const val TAG = "BleLink"

    enum class State { IDLE, SCANNING, CONNECTING, CONNECTED, DISCONNECTED, NO_PERMISSION, BT_OFF }

    interface Listener {
        fun onState(state: State, detail: String)
        fun onStatus(status: Protocol.GaugeStatus)
        fun onLineSent(line: String) {}
        fun onLine(line: String) {}
    }

    @Volatile var state: State = State.IDLE
        private set
    @Volatile var lastStatus: Protocol.GaugeStatus? = null
    @Volatile var lastFwVersion: String? = null
        private set
    @Volatile var connectedAddress: String? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<Listener>()
    private var appContext: Context? = null
    private var gatt: BluetoothGatt? = null
    private var navChar: BluetoothGattCharacteristic? = null
    private var mtu = 23
    private var wantConnected = false
    private var targetAddress: String? = null
    private var scanning = false
    private var reconnectDelayMs = 2_000L

    private val writeQueue = ArrayDeque<ByteArray>()
    private var writing = false

    fun addListener(l: Listener) { synchronized(listeners) { listeners.add(l) } }
    fun removeListener(l: Listener) { synchronized(listeners) { listeners.remove(l) } }

    private fun setState(s: State, detail: String = "") {
        state = s
        val copy = synchronized(listeners) { listeners.toList() }
        main.post { copy.forEach { it.onState(s, detail) } }
    }

    private fun adapter(ctx: Context): BluetoothAdapter? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    /** Start (or keep) a connection. [address] null = scan for the service. */
    @SuppressLint("MissingPermission")
    fun connect(context: Context, address: String?) {
        appContext = context.applicationContext
        targetAddress = address
        wantConnected = true
        if (state == State.CONNECTED || state == State.CONNECTING || scanning) return
        val ctx = appContext!!
        val adapter = adapter(ctx)
        if (adapter == null || !adapter.isEnabled) {
            setState(State.BT_OFF, "Bluetooth is off")
            scheduleReconnect()
            return
        }
        try {
            if (address != null) {
                connectTo(adapter.getRemoteDevice(address))
            } else {
                startScan(adapter)
            }
        } catch (e: SecurityException) {
            setState(State.NO_PERMISSION, "Bluetooth permission missing")
        } catch (e: IllegalArgumentException) {
            setState(State.DISCONNECTED, "Bad Bluetooth address")
        }
    }

    fun disconnect() {
        wantConnected = false
        main.removeCallbacksAndMessages(RECONNECT_TOKEN)
        stopScan()
        try { gatt?.disconnect(); gatt?.close() } catch (_: Exception) {}
        gatt = null; navChar = null; connectedAddress = null
        synchronized(writeQueue) { writeQueue.clear(); writing = false }
        setState(State.IDLE)
    }

    @SuppressLint("MissingPermission")
    private fun startScan(adapter: BluetoothAdapter) {
        val scanner = adapter.bluetoothLeScanner ?: run {
            setState(State.BT_OFF, "BLE scanner unavailable"); scheduleReconnect(); return
        }
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(Protocol.SERVICE_UUID)).build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanning = true
        setState(State.SCANNING, "Looking for ${Protocol.DEVICE_NAME}")
        try {
            scanner.startScan(listOf(filter), settings, scanCallback)
        } catch (e: SecurityException) {
            scanning = false
            setState(State.NO_PERMISSION, "Bluetooth scan permission missing")
        }
        // Don't scan forever at full power; retry cycle handles the rest.
        main.postDelayed({
            if (scanning && state == State.SCANNING) {
                stopScan(); scheduleReconnect()
            }
        }, 30_000)
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (!scanning) return
        scanning = false
        try {
            appContext?.let { adapter(it)?.bluetoothLeScanner?.stopScan(scanCallback) }
        } catch (_: Exception) {}
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = try { result.device.name } catch (_: SecurityException) { null }
            val advName = result.scanRecord?.deviceName
            fun known(n: String?) = n == Protocol.DEVICE_NAME || n == Protocol.LEGACY_DEVICE_NAME
            if (name != null && !known(name) && advName != null && !known(advName)) return
            stopScan()
            targetAddress = result.device.address
            // Remember it so future connects skip scanning.
            appContext?.let { Prefs(it).gaugeAddress = result.device.address }
            connectTo(result.device)
        }
        override fun onScanFailed(errorCode: Int) {
            scanning = false
            setState(State.DISCONNECTED, "Scan failed ($errorCode)")
            scheduleReconnect()
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectTo(device: BluetoothDevice) {
        val ctx = appContext ?: return
        setState(State.CONNECTING, device.address ?: "")
        try {
            gatt = if (Build.VERSION.SDK_INT >= 23) {
                device.connectGatt(ctx, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(ctx, false, gattCallback)
            }
        } catch (e: SecurityException) {
            setState(State.NO_PERMISSION, "Bluetooth connect permission missing")
        }
    }

    private fun scheduleReconnect() {
        if (!wantConnected) return
        main.removeCallbacksAndMessages(RECONNECT_TOKEN)
        val delay = reconnectDelayMs
        reconnectDelayMs = (reconnectDelayMs * 2).coerceAtMost(30_000L)
        main.postAtTime({
            val ctx = appContext
            if (wantConnected && ctx != null && state != State.CONNECTED) {
                state = State.IDLE
                connect(ctx, targetAddress)
            }
        }, RECONNECT_TOKEN, android.os.SystemClock.uptimeMillis() + delay)
    }

    private val RECONNECT_TOKEN = Any()

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedAddress = g.device.address
                try { g.requestMtu(247) } catch (_: Exception) {}
                // Discover after a short settle; some stacks drop it if rushed.
                main.postDelayed({ try { g.discoverServices() } catch (_: Exception) {} }, 300)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                navChar = null; connectedAddress = null
                synchronized(writeQueue) { writeQueue.clear(); writing = false }
                try { g.close() } catch (_: Exception) {}
                if (gatt === g) gatt = null
                setState(State.DISCONNECTED, "status $status")
                scheduleReconnect()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = newMtu
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val service = g.getService(Protocol.SERVICE_UUID)
            val nav = service?.getCharacteristic(Protocol.NAV_CHAR_UUID)
            val statusChar = service?.getCharacteristic(Protocol.STATUS_CHAR_UUID)
            if (nav == null) {
                setState(State.DISCONNECTED, "Gauge service not found")
                try { g.disconnect() } catch (_: Exception) {}
                return
            }
            navChar = nav
            reconnectDelayMs = 2_000L
            if (statusChar != null) {
                try {
                    g.setCharacteristicNotification(statusChar, true)
                    statusChar.getDescriptor(Protocol.CCCD_UUID)?.let { desc ->
                        writeDescriptor(g, desc,
                            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    }
                    g.readCharacteristic(statusChar)
                } catch (_: Exception) {}
            }
            setState(State.CONNECTED, g.device.address ?: "")
            pumpWrites()
        }

        @Deprecated("Pre-API-33 callback; framework delegates to this on old versions")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            handleStatusBytes(ch, ch.value)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray
        ) = handleStatusBytes(ch, value)

        @Deprecated("Pre-API-33 callback")
        override fun onCharacteristicRead(
            g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                @Suppress("DEPRECATION")
                handleStatusBytes(ch, ch.value)
            }
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt, ch: BluetoothGattCharacteristic,
            value: ByteArray, status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) handleStatusBytes(ch, value)
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int
        ) {
            synchronized(writeQueue) { writing = false }
            pumpWrites()
        }
    }

    private fun handleStatusBytes(ch: BluetoothGattCharacteristic, value: ByteArray?) {
        if (ch.uuid != Protocol.STATUS_CHAR_UUID || value == null) return
        val line = String(value, Charsets.UTF_8).trim()
        if (line.startsWith("OTA|VER|")) {
            lastFwVersion = line.removePrefix("OTA|VER|").trim()
        }
        if (line.startsWith("OTA|")) {
            val copy = synchronized(listeners) { listeners.toList() }
            main.post { copy.forEach { it.onLine(line) } }
            if (!line.startsWith("ST|")) return
        }
        val parsed = Protocol.parseStatus(line) ?: return
        lastStatus = parsed
        val copy = synchronized(listeners) { listeners.toList() }
        main.post { copy.forEach { it.onStatus(parsed) } }
    }

    @SuppressLint("MissingPermission")
    private fun writeDescriptor(
        g: BluetoothGatt, desc: BluetoothGattDescriptor, value: ByteArray
    ) {
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(desc, value)
        } else {
            @Suppress("DEPRECATION") desc.value = value
            @Suppress("DEPRECATION") g.writeDescriptor(desc)
        }
    }

    /** Queue one protocol line (newline added here). Safe from any thread. */
    fun send(line: String) {
        val bytes = (line.trim() + "\n").toByteArray(Charsets.UTF_8)
        val chunkSize = (mtu - 3).coerceIn(20, 512)
        synchronized(writeQueue) {
            var off = 0
            while (off < bytes.size) {
                val end = minOf(off + chunkSize, bytes.size)
                writeQueue.add(bytes.copyOfRange(off, end))
                off = end
            }
            // Bound the queue: stale nav lines are worthless.
            while (writeQueue.size > 200) writeQueue.poll()
        }
        val copy = synchronized(listeners) { listeners.toList() }
        main.post { copy.forEach { it.onLineSent(line.trim()) } }
        pumpWrites()
    }

    fun sendAll(lines: List<String>) = lines.forEach { send(it) }

    /** OTA lines must never be dropped by the stale-nav queue bound. */
    fun sendOta(line: String) {
        val bytes = (line.trim() + "\n").toByteArray(Charsets.UTF_8)
        val chunkSize = (mtu - 3).coerceIn(20, 512)
        synchronized(writeQueue) {
            var off = 0
            while (off < bytes.size) {
                val end = minOf(off + chunkSize, bytes.size)
                writeQueue.add(bytes.copyOfRange(off, end))
                off = end
            }
        }
        pumpWrites()
    }

    fun queueDepth(): Int = synchronized(writeQueue) { writeQueue.size }

    @SuppressLint("MissingPermission")
    private fun pumpWrites() {
        val g = gatt ?: return
        val ch = navChar ?: return
        val next: ByteArray
        synchronized(writeQueue) {
            if (writing) return
            next = writeQueue.poll() ?: return
            writing = true
        }
        val writeType = if (ch.properties and
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0 &&
            ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0
        ) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val ok = try {
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(ch, next, writeType) ==
                    BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION") ch.value = next
                ch.writeType = writeType
                @Suppress("DEPRECATION") g.writeCharacteristic(ch)
            }
        } catch (e: Exception) {
            Log.w(TAG, "write failed", e); false
        }
        if (!ok) {
            synchronized(writeQueue) { writing = false }
            // Retry shortly; connection state change will clear queue if dead.
            main.postDelayed({ pumpWrites() }, 250)
        } else if (writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
            // No callback guaranteed for no-response writes on some stacks.
            main.postDelayed({
                synchronized(writeQueue) { writing = false }
                pumpWrites()
            }, 30)
        }
    }

    /**
     * One-off scan used by the OBD2 picker: reports every BLE device seen.
     * Caller stops it with [stopObdScan]. Independent of the gauge link.
     */
    private var obdCallback: ScanCallback? = null

    @SuppressLint("MissingPermission")
    fun startObdScan(
        context: Context,
        onDevice: (name: String, address: String, rssi: Int) -> Unit,
        onError: (String) -> Unit
    ) {
        val adapter = adapter(context)
        if (adapter == null || !adapter.isEnabled) { onError("Bluetooth is off"); return }
        stopObdScan(context)
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName
                    ?: try { result.device.name } catch (_: SecurityException) { null }
                    ?: "(no name)"
                val addr = result.device.address ?: return
                main.post { onDevice(name, addr, result.rssi) }
            }
            override fun onScanFailed(errorCode: Int) {
                main.post { onError("Scan failed ($errorCode)") }
            }
        }
        obdCallback = cb
        try {
            adapter.bluetoothLeScanner?.startScan(
                null,
                ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                cb
            ) ?: onError("BLE scanner unavailable")
        } catch (e: SecurityException) {
            onError("Bluetooth scan permission missing")
        }
    }

    @SuppressLint("MissingPermission")
    fun stopObdScan(context: Context) {
        val cb = obdCallback ?: return
        obdCallback = null
        try { adapter(context)?.bluetoothLeScanner?.stopScan(cb) } catch (_: Exception) {}
    }
}

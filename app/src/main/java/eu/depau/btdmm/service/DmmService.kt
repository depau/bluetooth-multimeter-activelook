package eu.depau.btdmm.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import com.activelook.activelooksdk.DiscoveredGlasses
import com.activelook.activelooksdk.Glasses
import com.activelook.activelooksdk.Sdk
import com.activelook.activelooksdk.types.Rotation
import eu.depau.btdmm.MainActivity
import eu.depau.btdmm.protocol.DmmMeasurement
import eu.depau.btdmm.protocol.DmmParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

class DmmService : Service() {

    enum class ConnectionState {
        DISCONNECTED,
        SCANNING,
        CONNECTING,
        CONNECTED,
        ERROR
    }

    private val binder = LocalBinder()

    // Service state exposed to UI via StateFlow
    private val _dmmState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val dmmState: StateFlow<ConnectionState> = _dmmState

    private val _glassesState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val glassesState: StateFlow<ConnectionState> = _glassesState

    private val _lastMeasurement = MutableStateFlow<DmmMeasurement?>(null)
    val lastMeasurement: StateFlow<DmmMeasurement?> = _lastMeasurement

    private val _statusMessage = LogStateFlow("Service started")
    val statusMessage: StateFlow<String> = _statusMessage

    // Reconnection & execution control flags
    private var shouldDmmBeConnected = false
    private var shouldGlassesBeConnected = false

    // Bluetooth DMM variables
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var dmmGatt: BluetoothGatt? = null
    private var isDmmScanning = false

    // ActiveLook Glasses variables
    private var activeLookSdk: Sdk? = null
    private var connectedGlasses: Glasses? = null
    private var isGlassesScanning = false
    private var isServiceInForeground = false
    private var hasLoggedFonts = false

    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null

    // Scan callback for DMM
    private val dmmScanCallback = object : ScanCallback() {
        @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN])
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            val name = if (hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) {
                device.name
            } else {
                null
            }
            Log.d(TAG, "DMM scan result: device=${device.address}, name=$name")
            if (name == DMM_NAME) {
                _statusMessage.value = "DMM found: ${device.address}. Connecting..."
                stopDmmScan()
                connectToDmmGatt(device)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.e(TAG, "DMM scan failed: $errorCode")
            _statusMessage.value = "DMM scan failed: error $errorCode"
            _dmmState.value = ConnectionState.ERROR
            scheduleDmmReconnect()
        }
    }

    // GATT Callback for DMM
    private val dmmGattCallback = object : BluetoothGattCallback() {
        @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            Log.d(TAG, "DMM GATT state change: status=$status, newState=$newState")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.e(TAG, "DMM GATT error: status=$status")
                handleDmmDisconnect(gatt)
                return
            }

            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    Log.d(TAG, "DMM GATT connected. Discovering services...")
                    _statusMessage.value = "DMM connected. Discovering services..."
                    _dmmState.value = ConnectionState.CONNECTING
                    if (hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) {
                        gatt.discoverServices()
                    } else {
                        _statusMessage.value = "Missing bluetooth connect permission"
                        _dmmState.value = ConnectionState.ERROR
                    }
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    Log.d(TAG, "DMM GATT disconnected.")
                    handleDmmDisconnect(gatt)
                }
            }
        }

        @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            Log.d(TAG, "DMM services discovered: status=$status")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                _statusMessage.value = "DMM service discovery failed: $status"
                handleDmmDisconnect(gatt)
                return
            }

            val characteristic = findDmmCharacteristic(gatt)
            if (characteristic != null) {
                Log.d(TAG, "DMM characteristic found: enabling notifications")
                _statusMessage.value = "DMM ready: receiving measurements"
                _dmmState.value = ConnectionState.CONNECTED
                enableDmmNotifications(gatt, characteristic)
            } else {
                Log.e(TAG, "DMM characteristic NOT found")
                _statusMessage.value = "DMM characteristic not found on device"
                handleDmmDisconnect(gatt)
            }
        }

        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            val data = characteristic.value ?: return
            processRawDmmData(data)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            processRawDmmData(value)
        }
    }

    inner class LocalBinder : Binder() {
        fun getService(): DmmService = this@DmmService
    }

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate service")
        createNotificationChannel()

        // Acquire WakeLock to prevent device from sleeping while reading measurements
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock =
            powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BTDMM::DmmServiceWakeLock")
                .apply {
                    setReferenceCounted(false)
                }

        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter

        initializeActiveLookSdk()
    }

    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT])
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand service: action=${intent?.action}")
        if (intent?.action == ACTION_DISCONNECT) {
            disconnectDmm()
            disconnectGlasses()
            stopSelf()
            return START_NOT_STICKY
        }
        // FGS is started when connection is initiated and permissions are guaranteed to be present.
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder {
        Log.d(TAG, "onBind service")
        return binder
    }

    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT])
    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "onDestroy service")
        cleanup()
    }

    // --- DMM Control ---

    fun connectDmm() {
        shouldDmmBeConnected = true
        _statusMessage.value = "Connecting DMM..."
        acquireWakeLock()
        if (canStartForegroundService()) {
            startForegroundServiceNotification("Connecting DMM...")
        }
        startDmmScan()
    }

    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN])
    fun disconnectDmm() {
        shouldDmmBeConnected = false
        _statusMessage.value = "DMM disconnected manually"
        stopDmmScan()
        disconnectDmmGatt()
        _dmmState.value = ConnectionState.DISCONNECTED
        _lastMeasurement.value = null
        checkReleaseWakeLock()
        checkStopForeground()
    }

    private fun startDmmScan() {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _statusMessage.value = "Bluetooth is disabled"
            _dmmState.value = ConnectionState.ERROR
            return
        }

        if (!hasPermission(Manifest.permission.BLUETOOTH_SCAN) || !hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) {
            _statusMessage.value = "Permissions missing for BLE Scan"
            _dmmState.value = ConnectionState.ERROR
            return
        }

        if (isDmmScanning) return

        Log.d(TAG, "Starting DMM BLE Scan...")
        _statusMessage.value = "Scanning for DMM..."
        _dmmState.value = ConnectionState.SCANNING

        try {
            isDmmScanning = true
            adapter.bluetoothLeScanner?.startScan(dmmScanCallback)
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException starting DMM scan", e)
            _statusMessage.value = "SecurityException: ${e.message}"
            _dmmState.value = ConnectionState.ERROR
            isDmmScanning = false
        }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_SCAN)
    private fun stopDmmScan() {
        if (!isDmmScanning) return
        Log.d(TAG, "Stopping DMM BLE Scan")
        isDmmScanning = false
        if (hasPermission(Manifest.permission.BLUETOOTH_SCAN)) {
            try {
                bluetoothAdapter?.bluetoothLeScanner?.stopScan(dmmScanCallback)
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping DMM scan", e)
            }
        }
    }

    private fun connectToDmmGatt(device: BluetoothDevice) {
        if (!hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) {
            _statusMessage.value = "Permission BLUETOOTH_CONNECT missing"
            _dmmState.value = ConnectionState.ERROR
            return
        }

        _statusMessage.value = "Connecting to GATT..."
        _dmmState.value = ConnectionState.CONNECTING

        try {
            dmmGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(this, false, dmmGattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                device.connectGatt(this, false, dmmGattCallback)
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException connecting GATT", e)
            _statusMessage.value = "SecurityException connecting: ${e.message}"
            _dmmState.value = ConnectionState.ERROR
            scheduleDmmReconnect()
        }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun disconnectDmmGatt() {
        val gatt = dmmGatt
        if (gatt != null) {
            if (hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) {
                try {
                    gatt.disconnect()
                    gatt.close()
                } catch (e: Exception) {
                    Log.e(TAG, "Error disconnecting DMM GATT", e)
                }
            }
            dmmGatt = null
        }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun handleDmmDisconnect(gatt: BluetoothGatt) {
        try {
            if (hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) {
                gatt.close()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error closing gatt", e)
        }
        if (dmmGatt == gatt) {
            dmmGatt = null
        }
        _dmmState.value = ConnectionState.DISCONNECTED
        _lastMeasurement.value = null

        if (shouldDmmBeConnected) {
            _statusMessage.value = "DMM disconnected unexpectedly. Reconnecting..."
            scheduleDmmReconnect()
        } else {
            _statusMessage.value = "DMM disconnected"
            checkReleaseWakeLock()
        }
        updateNotification()
    }

    private fun scheduleDmmReconnect() {
        if (!shouldDmmBeConnected) return
        _dmmState.value = ConnectionState.SCANNING
        handler.removeCallbacksAndMessages(DMM_RECONNECT_TOKEN)
        handler.postAtTime({
            if (shouldDmmBeConnected && dmmGatt == null) {
                Log.d(TAG, "Retrying DMM Scan & Connection...")
                startDmmScan()
            }
        }, DMM_RECONNECT_TOKEN, android.os.SystemClock.uptimeMillis() + 5000L)
    }

    private fun findDmmCharacteristic(gatt: BluetoothGatt): BluetoothGattCharacteristic? {
        for (service in gatt.services) {
            val char = service.getCharacteristic(DMM_CHARACTERISTIC_UUID)
            if (char != null) return char
        }
        return null
    }

    private fun enableDmmNotifications(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ) {
        if (!hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) return
        try {
            gatt.setCharacteristicNotification(characteristic, true)
            val descriptor = characteristic.getDescriptor(CCCD_UUID)
            if (descriptor != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(
                        descriptor,
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    )
                } else {
                    @Suppress("DEPRECATION")
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    gatt.writeDescriptor(descriptor)
                }
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException enabling notifications", e)
        }
    }

    private fun processRawDmmData(data: ByteArray) {
        if (data.size != 11) {
            Log.w(TAG, "Received DMM packet with invalid size: ${data.size}")
            return
        }
        try {
            val measurement = DmmParser.parse(data)
            _lastMeasurement.value = measurement
            updateNotification()
            sendMeasurementToGlasses(measurement)
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing DMM raw data", e)
        }
    }

    // --- ActiveLook Glasses Control ---

    private fun initializeActiveLookSdk() {
        try {
            activeLookSdk = Sdk.init(
                applicationContext,
                Consumer { Log.d(TAG, "Glasses update start") },
                Consumer { pair -> pair.second.run() },
                Consumer { Log.d(TAG, "Glasses update progress") },
                Consumer { Log.d(TAG, "Glasses update success") },
                Consumer { Log.d(TAG, "Glasses update error") }
            )
            Log.d(TAG, "ActiveLook SDK initialized successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize ActiveLook SDK", e)
        }
    }

    fun connectGlasses() {
        shouldGlassesBeConnected = true
        _statusMessage.value = "Connecting Glasses..."
        if (canStartForegroundService()) {
            startForegroundServiceNotification("Connecting Glasses...")
        }
        startGlassesScan()
    }

    fun disconnectGlasses() {
        shouldGlassesBeConnected = false
        _statusMessage.value = "Glasses disconnected manually"
        stopGlassesScan()
        disconnectGlassesDevice()
        _glassesState.value = ConnectionState.DISCONNECTED
        checkStopForeground()
    }

    private fun startGlassesScan() {
        val sdk = activeLookSdk ?: Sdk.getInstance()
        if (sdk == null) {
            _statusMessage.value = "ActiveLook SDK not initialized"
            _glassesState.value = ConnectionState.ERROR
            return
        }

        if (isGlassesScanning) return

        Log.d(TAG, "Starting Glasses scan...")
        _statusMessage.value = "Scanning for glasses..."
        _glassesState.value = ConnectionState.SCANNING

        try {
            isGlassesScanning = true
            sdk.startScan(Consumer { discoveredGlasses ->
                Log.d(
                    TAG,
                    "Discovered glasses: ${discoveredGlasses.name} - ${discoveredGlasses.address}"
                )
                _statusMessage.value = "Glasses found: ${discoveredGlasses.name}. Connecting..."
                stopGlassesScan()
                connectToGlassesDevice(discoveredGlasses)
            })
        } catch (e: Exception) {
            Log.e(TAG, "Error starting glasses scan", e)
            _statusMessage.value = "Error starting glasses scan: ${e.message}"
            _glassesState.value = ConnectionState.ERROR
            isGlassesScanning = false
            scheduleGlassesReconnect()
        }
    }

    private fun stopGlassesScan() {
        if (!isGlassesScanning) return
        Log.d(TAG, "Stopping Glasses scan")
        isGlassesScanning = false
        try {
            activeLookSdk?.stopScan()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping glasses scan", e)
        }
    }

    private fun connectToGlassesDevice(discovered: DiscoveredGlasses) {
        _glassesState.value = ConnectionState.CONNECTING
        try {
            discovered.connect(
                { glasses ->
                    Log.d(TAG, "Glasses connected successfully: ${glasses.name}")
                    connectedGlasses = glasses
                    _glassesState.value = ConnectionState.CONNECTED
                    _statusMessage.value = "Glasses connected: ${glasses.name}"

                    // Set standard disconnect listener
                    glasses.setOnDisconnected(Consumer { disconnected ->
                        Log.d(TAG, "Glasses disconnected callback triggered")
                        handleGlassesDisconnect(disconnected)
                    })

                    // Power on display, select default layout config, clear screen and draw welcoming message
                    glasses.power(true)
                    glasses.cfgSet("ALooK")
                    glasses.clear()
                    glasses.fontList { fonts ->
                        for (font in fonts) {
                            Log.d(TAG, "Available Font: id=${font.id}, height=${font.height}")
                        }
                    }
                    glasses.txt(
                        280.toShort(),
                        100.toShort(),
                        Rotation.TOP_LR,
                        0x0A.toByte(), // Medium font
                        0xFF.toByte(), // Max brightness
                        "BT DMM Ready"
                    )
                },
                { failed ->
                    Log.e(TAG, "Glasses connection failed: ${failed.address}")
                    _statusMessage.value = "Glasses connection failed"
                    _glassesState.value = ConnectionState.ERROR
                    scheduleGlassesReconnect()
                },
                { disconnected ->
                    Log.d(TAG, "Glasses disconnected callback")
                    handleGlassesDisconnect(disconnected)
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Exception during glasses connection setup", e)
            _statusMessage.value = "Glasses connection setup error: ${e.message}"
            _glassesState.value = ConnectionState.ERROR
            scheduleGlassesReconnect()
        }
    }

    private fun disconnectGlassesDevice() {
        val glasses = connectedGlasses
        if (glasses != null) {
            try {
                glasses.disconnect()
            } catch (e: Exception) {
                Log.e(TAG, "Error disconnecting glasses", e)
            }
            connectedGlasses = null
        }
    }

    private fun handleGlassesDisconnect(glasses: Glasses) {
        if (connectedGlasses == glasses) {
            connectedGlasses = null
        }
        _glassesState.value = ConnectionState.DISCONNECTED
        if (shouldGlassesBeConnected) {
            _statusMessage.value = "Glasses disconnected. Reconnecting..."
            scheduleGlassesReconnect()
        } else {
            _statusMessage.value = "Glasses disconnected"
        }
    }

    private fun scheduleGlassesReconnect() {
        if (!shouldGlassesBeConnected) return
        _glassesState.value = ConnectionState.SCANNING
        handler.removeCallbacksAndMessages(GLASSES_RECONNECT_TOKEN)
        handler.postAtTime({
            if (shouldGlassesBeConnected && connectedGlasses == null) {
                Log.d(TAG, "Retrying Glasses Scan & Connection...")
                startGlassesScan()
            }
        }, GLASSES_RECONNECT_TOKEN, android.os.SystemClock.uptimeMillis() + 5000L)
    }

    private fun sendMeasurementToGlasses(measurement: DmmMeasurement) {
        val glasses = connectedGlasses ?: return
        try {
            // Log available fonts on first connection to check details
            if (!hasLoggedFonts) {
                hasLoggedFonts = true
                glasses.fontList { fonts ->
                    for (font in fonts) {
                        Log.d(TAG, "Available Font: id=${font.id}, height=${font.height}")
                    }
                }
            }

            // Stack elements using holdFlush or just clear and draw
            // We do a holdFlush action to stack the drawing operations, preventing screen flickering
            glasses.holdFlush(com.activelook.activelooksdk.types.holdFlushAction.HOLD)

            glasses.clear()

            // Set max color/brightness for graphic elements
            glasses.color(0x0F.toByte())

            // Draw a temporary border around the screen (inset by 2 pixels to prevent edge clipping)
            if (SHOW_DEBUG_BORDER) {
                glasses.rect(2.toShort(), 2.toShort(), 301.toShort(), 253.toShort())
            }

            val rawVal = measurement.displayedValue.trim()
            val unitStr = (measurement.valueUnit ?: "").replace("Ω", "Ohm").trim()

            // 1. Format active icons (AC/DC, Auto, etc.)
            val targetLabels =
                listOf("AC", "DC", "AUTO", "HOLD", "BUZZ", "DIODE", "MAX", "MIN", "BATT")
            val iconList = measurement.displayedIcons
                .map { it.label }
                .filter { it in targetLabels }
            val statusStr = iconList.joinToString(" ")

            // Determine if this is a negative number (to stabilize sign position)
            val isNegativeNumber = rawVal.startsWith("-") && rawVal.any { it.isDigit() }

            if (isNegativeNumber) {
                val cleanVal = rawVal.substring(1)
                val valWidth = estimateTextWidth(cleanVal, 64)
                val valStartX = (152 + valWidth / 2).coerceIn(0, 303).toShort()

                // Draw clean numeric value using custom font 0x03 (height 64)
                glasses.txt(
                    valStartX,
                    145.toShort(), // Moved up (centered at 128 + offset)
                    Rotation.TOP_LR,
                    0x03.toByte(), // Custom font (64px)
                    0xFF.toByte(),
                    cleanVal
                )

                // Draw minus sign separately at fixed location to the left
                val minusWidth = estimateTextWidth("-", 64)
                val minusStartX = (valStartX + minusWidth).coerceIn(0, 303).toShort()
                glasses.txt(
                    minusStartX,
                    145.toShort(),
                    Rotation.TOP_LR,
                    0x03.toByte(),
                    0xFF.toByte(),
                    "-"
                )
            } else {
                // Positive number or text display (Auto, EF, ---, OL): draw centered as single string using 0x03 (height 64)
                val valWidth = estimateTextWidth(rawVal, 64)
                val valStartX = (152 + valWidth / 2).coerceIn(0, 303).toShort()

                glasses.txt(
                    valStartX,
                    145.toShort(),
                    Rotation.TOP_LR,
                    0x03.toByte(), // Custom font (64px)
                    0xFF.toByte(),
                    rawVal
                )
            }

            // 2. Draw unit below the numbers using smaller font (0x00 - height 24)
            if (unitStr.isNotEmpty()) {
                val unitWidth = estimateTextWidth(unitStr, 24)
                val unitStartX = (152 + unitWidth / 2).coerceIn(0, 303).toShort()
                glasses.txt(
                    unitStartX,
                    60.toShort(), // Below center
                    Rotation.TOP_LR,
                    0x00.toByte(), // Built-in font (24px)
                    0xFF.toByte(),
                    unitStr
                )
            }

            // 3. Draw active icons (status) above the numbers using smaller font (0x00 - height 24)
            if (statusStr.isNotEmpty()) {
                val statusWidth = estimateTextWidth(statusStr, 24)
                val statusStartX = (152 + statusWidth / 2).coerceIn(0, 303).toShort()
                glasses.txt(
                    statusStartX,
                    230.toShort(), // Above center
                    Rotation.TOP_LR,
                    0x00.toByte(), // Built-in font (24px)
                    0xFF.toByte(),
                    statusStr
                )
            }

            glasses.holdFlush(com.activelook.activelooksdk.types.holdFlushAction.FLUSH)
        } catch (e: Exception) {
            Log.e(TAG, "Error writing to glasses", e)
        }
    }

    // --- WakeLock and Power Management ---

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(10 * 60 * 1000L /* 10 minutes max fallback */)
                Log.d(TAG, "WakeLock acquired")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to acquire WakeLock", e)
        }
    }

    private fun checkReleaseWakeLock() {
        if (!shouldDmmBeConnected) {
            try {
                if (wakeLock?.isHeld == true) {
                    wakeLock?.release()
                    Log.d(TAG, "WakeLock released")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to release WakeLock", e)
            }
        }
    }

    // --- Foreground Service Notification Setup ---

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelName = "DMM Service Channel"
            val channelDesc = "Real-time DMM measurements display"
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(CHANNEL_ID, channelName, importance).apply {
                description = channelDesc
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun startForegroundServiceNotification(contentText: String) {
        val notification = createNotification(contentText)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isServiceInForeground = true
        } catch (e: Exception) {
            Log.e(TAG, "Error starting foreground service", e)
        }
    }

    private fun checkStopForeground() {
        if (!shouldDmmBeConnected && !shouldGlassesBeConnected) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                isServiceInForeground = false
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping foreground", e)
            }
        } else {
            updateNotification()
        }
    }

    private fun updateNotification() {
        if (!isServiceInForeground) return
        val measurement = _lastMeasurement.value
        val text = if (measurement != null) {
            val unitStr = measurement.valueUnit ?: ""
            val valStr = "${measurement.displayedValue} $unitStr".trim()
            val extraIcons =
                measurement.displayedIcons.filter { it.label in listOf("AC", "DC", "AUTO", "HOLD") }
                    .joinToString(" ") { it.label }
            if (extraIcons.isNotEmpty()) "$extraIcons: $valStr" else valStr
        } else {
            when (_dmmState.value) {
                ConnectionState.DISCONNECTED -> "DMM Disconnected"
                ConnectionState.SCANNING -> "Scanning for DMM..."
                ConnectionState.CONNECTING -> "Connecting to DMM..."
                ConnectionState.CONNECTED -> "DMM Connected. Waiting for data..."
                ConnectionState.ERROR -> "DMM Connection Error"
            }
        }

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, createNotification(text))
    }

    private fun createNotification(contentText: String): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val disconnectIntent = Intent(this, DmmService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPendingIntent = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val glassesText = when (_glassesState.value) {
            ConnectionState.CONNECTED -> "Glasses Connected"
            ConnectionState.CONNECTING -> "Glasses Connecting..."
            ConnectionState.SCANNING -> "Scanning Glasses..."
            else -> ""
        }

        val subtext = if (glassesText.isNotEmpty()) "DMM Viewer ($glassesText)" else "DMM Viewer"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Digital Multimeter")
            .setContentText(contentText)
            .setSubText(subtext)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Disconnect",
                disconnectPendingIntent
            )
            .build()
    }

    @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN])
    private fun cleanup() {
        stopDmmScan()
        disconnectDmmGatt()
        stopGlassesScan()
        disconnectGlassesDevice()
        handler.removeCallbacksAndMessages(null)
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing wakeLock in cleanup", e)
        }
    }

    private fun estimateTextWidth(text: String, fontHeight: Int): Int {
        var width = 0.0
        for (char in text) {
            width += when (char) {
                '.', ',' -> 0.25 * fontHeight
                '-', '+' -> 0.40 * fontHeight
                ' ' -> 0.30 * fontHeight
                '1' -> 0.45 * fontHeight
                'm', 'M', 'W' -> 0.70 * fontHeight
                else -> 0.55 * fontHeight
            }
        }
        return width.toInt()
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            permission
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun canStartForegroundService(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            true
        }
    }

    companion object {
        private const val TAG = "DmmService"
        private const val CHANNEL_ID = "DmmServiceChannel"
        private const val NOTIFICATION_ID = 2394

        private const val DMM_NAME = "Bluetooth DMM"
        private val DMM_CHARACTERISTIC_UUID =
            UUID.fromString("0000fff4-0000-1000-8000-00805f9b34fb")
        private val CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private val DMM_RECONNECT_TOKEN = Any()
        private val GLASSES_RECONNECT_TOKEN = Any()

        // Feature flags and service actions
        const val ACTION_DISCONNECT = "eu.depau.btdmm.action.DISCONNECT"
        private const val SHOW_DEBUG_BORDER = false
    }
}

class LogStateFlow(initial: String) : kotlinx.coroutines.flow.StateFlow<String> {
    private val _flow = kotlinx.coroutines.flow.MutableStateFlow(initial)
    private val logLines = mutableListOf<String>()

    init {
        val time =
            java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        logLines.add("[$time] $initial")
        _flow.value = logLines.joinToString("\n")
    }

    override var value: String
        get() = _flow.value
        set(newValue) {
            val time =
                java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            val formatted = "[$time] $newValue"
            logLines.add(formatted)
            if (logLines.size > 30) {
                logLines.removeAt(0)
            }
            _flow.value = logLines.joinToString("\n")
        }

    override val replayCache: List<String>
        get() = _flow.replayCache

    override suspend fun collect(collector: kotlinx.coroutines.flow.FlowCollector<String>): Nothing {
        _flow.collect(collector)
        throw AssertionError("collect on LogStateFlow should never return")
    }
}


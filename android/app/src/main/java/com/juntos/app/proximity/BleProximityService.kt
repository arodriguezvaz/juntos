package com.juntos.app.proximity

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.juntos.app.JuntosApplication
import com.juntos.app.MainActivity
import com.juntos.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class BleProximityService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var advertiser: BluetoothLeAdvertiser? = null
    private var scanner: BluetoothLeScanner? = null
    private var isAdvertising = false
    private var isScanning = false
    private var scanRetryJob: Job? = null
    private var watchdogJob: Job? = null
    private var lastNotifiedBtState: Boolean? = null
    private var activeServiceUuid: UUID? = null

    private val isPosting = AtomicBoolean(false)
    private var firstValidDetectionAt = 0L
    private var lastReportedAt = 0L

    private val btStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_ON -> {
                    Log.i(TAG, "Bluetooth encendido (STATE_ON); iniciando BLE")
                    startBleOperations()
                }
                BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> {
                    Log.i(TAG, "Bluetooth apagado; deteniendo BLE")
                    stopBleOperations()
                    updateNotification(false)
                }
            }
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            isAdvertising = true
        }

        override fun onStartFailure(errorCode: Int) {
            if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) {
                isAdvertising = true
                Log.i(TAG, "BLE advertise ya estaba activo")
                return
            }
            isAdvertising = false
            Log.w(TAG, "BLE advertise failed with code=$errorCode; continuing with scan only")
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleScanResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.maxByOrNull { it.rssi }?.let(::handleScanResult)
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            Log.w(TAG, "BLE scan failed with code=$errorCode; retrying")
            scheduleScanRetry()
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        ContextCompat.registerReceiver(
            this,
            btStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!BleConfig.hasRequiredBleServicePermissions(this) || !BleConfig.hasBleHardware(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val btEnabled = BleConfig.isBluetoothEnabled(this)
        val notification = buildNotification(btEnabled)
        lastNotifiedBtState = btEnabled
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                BleConfig.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(BleConfig.NOTIFICATION_ID, notification)
        }

        startBleOperations()
        startWatchdogIfNeeded()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        watchdogJob?.cancel()
        watchdogJob = null
        stopBleOperations()
        runCatching { unregisterReceiver(btStateReceiver) }
        serviceScope.cancel()
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun startBleOperations() {
        if (!BleConfig.hasRequiredBleServicePermissions(this)) {
            stopBleOperations()
            stopSelf()
            return
        }

        serviceScope.launch(Dispatchers.Main) {
            val settings = withContext(Dispatchers.IO) {
                (application as JuntosApplication).container.settingsStore.getCurrent()
            }
            if (!isActive) return@launch
            startBleOperations(BleConfig.resolveServiceUuid(settings.bleServiceUuid))
        }
    }

    @SuppressLint("MissingPermission")
    private fun startBleOperations(resolvedUuid: UUID) {
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            stopBleOperations()
            updateNotification(false)
            Log.i(TAG, "Bluetooth apagado; esperando STATE_ON")
            return
        }

        updateNotification(true)

        if (activeServiceUuid != null && activeServiceUuid != resolvedUuid) {
            Log.i(TAG, "UUID BLE del servidor cambiado; reiniciando advertising y scan")
            stopBleOperations()
        }
        activeServiceUuid = resolvedUuid

        if (!isAdvertising &&
            BleConfig.hasBleAdvertisePermission(this) &&
            adapter.isMultipleAdvertisementSupported
        ) {
            val adv = adapter.bluetoothLeAdvertiser
            if (adv != null) {
                advertiser = adv
                val settings = AdvertiseSettings.Builder()
                    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
                    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                    .setConnectable(false)
                    .build()
                val data = AdvertiseData.Builder()
                    .setIncludeDeviceName(false)
                    .setIncludeTxPowerLevel(false)
                    .addServiceUuid(ParcelUuid(resolvedUuid))
                    .build()
                runCatching {
                    adv.startAdvertising(settings, data, advertiseCallback)
                    Log.i(TAG, "BLE advertising iniciado")
                }.onFailure { Log.w(TAG, "Error starting BLE advertising", it) }
            }
        }

        if (!isScanning && BleConfig.hasBleScanPermission(this)) {
            val bleScanner = adapter.bluetoothLeScanner
            if (bleScanner != null) {
                scanner = bleScanner
                val filter = ScanFilter.Builder()
                    .setServiceUuid(ParcelUuid(resolvedUuid))
                    .build()
                val scanSettings = ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
                    .setReportDelay(BleConfig.SCAN_REPORT_DELAY_MS)
                    .build()
                runCatching {
                    bleScanner.startScan(listOf(filter), scanSettings, scanCallback)
                    isScanning = true
                    Log.i(TAG, "BLE scan iniciado")
                }.onFailure {
                    isScanning = false
                    Log.w(TAG, "Error starting BLE scan", it)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBleOperations() {
        scanRetryJob?.cancel()
        scanRetryJob = null
        if (isAdvertising) {
            runCatching { advertiser?.stopAdvertising(advertiseCallback) }
            isAdvertising = false
        }
        if (isScanning) {
            runCatching { scanner?.stopScan(scanCallback) }
            isScanning = false
        }
    }

    private fun scheduleScanRetry() {
        if (scanRetryJob?.isActive == true) return
        scanRetryJob = serviceScope.launch(Dispatchers.Main) {
            delay(15_000L)
            startBleOperations()
        }
    }

    private fun startWatchdogIfNeeded() {
        if (watchdogJob?.isActive == true) return
        watchdogJob = serviceScope.launch(Dispatchers.Main) {
            while (isActive) {
                delay(BleConfig.WATCHDOG_INTERVAL_MS)
                Log.i(TAG, "Watchdog: rearmando scan + advertising")
                stopBleOperations()
                startBleOperations()
            }
        }
    }

    private fun handleScanResult(result: ScanResult) {
        val rssi = result.rssi
        if (rssi < BleConfig.MIN_RSSI) return

        val now = SystemClock.elapsedRealtime()
        // Exigir 2 detecciones válidas dentro de CONFIRM_WINDOW_MS para filtrar picos
        if (firstValidDetectionAt == 0L || now - firstValidDetectionAt > BleConfig.CONFIRM_WINDOW_MS) {
            firstValidDetectionAt = now
            return
        }

        if (lastReportedAt != 0L && now - lastReportedAt < BleConfig.REPORT_THROTTLE_MS) {
            return
        }

        if (!isPosting.compareAndSet(false, true)) return

        serviceScope.launch {
            try {
                val app = application as JuntosApplication
                val settings = app.container.settingsStore.getCurrent()
                if (!settings.isConfigured || settings.locationPaused) {
                    return@launch
                }
                app.container.repository.sendProximityPing(rssi)
                lastReportedAt = SystemClock.elapsedRealtime()
                firstValidDetectionAt = 0L
            } catch (e: Exception) {
                Log.w(TAG, "Failed to send proximity ping", e)
            } finally {
                isPosting.set(false)
            }
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            BleConfig.NOTIFICATION_CHANNEL_ID,
            "Detección de cercanía",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Detecta cuando estáis cerca mediante Bluetooth de bajo consumo"
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(btEnabled: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (btEnabled) {
            "Detección de cercanía activa"
        } else {
            "Bluetooth apagado · se reanudará al encenderlo"
        }
        return NotificationCompat.Builder(this, BleConfig.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Juntos")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .build()
    }

    private fun updateNotification(btEnabled: Boolean) {
        if (lastNotifiedBtState == btEnabled) return
        lastNotifiedBtState = btEnabled
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(BleConfig.NOTIFICATION_ID, buildNotification(btEnabled))
        }
    }

    companion object {
        private const val TAG = "BleProximityService"
    }
}

package com.juntos.app.proximity

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.UUID

object BleConfig {
    /** UUID de reserva para servidores antiguos que no anuncian `ble_service_uuid`. */
    val DEFAULT_SERVICE_UUID: UUID = UUID.fromString("a7f3c8e0-5b2a-4d1e-9c4f-8a1b2c3d4e5f")

    const val MIN_RSSI = -85
    const val CONFIRM_WINDOW_MS = 30_000L
    const val REPORT_THROTTLE_MS = 5 * 60_000L
    const val SCAN_REPORT_DELAY_MS = 5_000L
    const val WATCHDOG_INTERVAL_MS = 10 * 60_000L

    const val NOTIFICATION_CHANNEL_ID = "juntos_ble_proximity"
    const val NOTIFICATION_ID = 2001

    fun requiredRuntimePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            emptyArray()
        }
    }

    fun hasBleHardware(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    /** Resuelve el UUID del servidor actual, con fallback al valor por defecto. */
    fun resolveServiceUuid(raw: String?): UUID {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return DEFAULT_SERVICE_UUID
        return runCatching { UUID.fromString(clean) }.getOrDefault(DEFAULT_SERVICE_UUID)
    }

    fun isBluetoothEnabled(context: Context): Boolean {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return manager?.adapter?.isEnabled == true
    }

    fun hasBleScanPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasBleAdvertisePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_ADVERTISE,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasBleConnectPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasRequiredBleServicePermissions(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasBleScanPermission(context) && hasBleConnectPermission(context)
        } else {
            hasBleScanPermission(context)
        }
    }

    fun hasAllBlePermissions(context: Context): Boolean {
        val perms = requiredRuntimePermissions()
        if (perms.isEmpty()) return hasBleScanPermission(context)
        return perms.all { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
    }
}

package com.hiresplayer.core.usbdac

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface UsbDacState {
    data object Disconnected : UsbDacState
    data class PermissionRequired(val device: UsbDevice) : UsbDacState
    data class Ready(
        val deviceName: String,
        val vendorId: Int,
        val productId: Int,
        val fileDescriptor: Int,
        val rawDescriptors: ByteArray
    ) : UsbDacState
    data class Error(val message: String) : UsbDacState
}

class UsbConnectionManager(private val context: Context) {

    companion object {
        private const val ACTION_USB_PERMISSION = "com.hiresplayer.USB_PERMISSION"
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    private val _state = MutableStateFlow<UsbDacState>(UsbDacState.Disconnected)
    val state: StateFlow<UsbDacState> = _state.asStateFlow()

    private var activeConnection: UsbDeviceConnection? = null
    private val claimedInterfaces = mutableListOf<UsbInterface>()

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }

            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (granted && device != null) {
                        openAndClaimDac(device)
                    } else {
                        _state.value = UsbDacState.Error("Izin akses USB DAC ditolak.")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    if (device != null && isAudioDevice(device)) {
                        requestOrOpen(device)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    releaseCurrentDac()
                }
            }
        }
    }

    fun register() {
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(usbReceiver, filter)
        }

        scanConnectedDevices()
    }

    fun unregister() {
        runCatching { context.unregisterReceiver(usbReceiver) }
        releaseCurrentDac()
    }

    fun scanConnectedDevices() {
        val audioDevice = usbManager.deviceList.values.firstOrNull { isAudioDevice(it) }
        if (audioDevice != null) {
            requestOrOpen(audioDevice)
        } else {
            _state.value = UsbDacState.Disconnected
        }
    }

    fun requestOrOpen(device: UsbDevice) {
        if (usbManager.hasPermission(device)) {
            openAndClaimDac(device)
        } else {
            _state.value = UsbDacState.PermissionRequired(device)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val permissionIntent = PendingIntent.getBroadcast(
                context,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
                flags
            )
            usbManager.requestPermission(device, permissionIntent)
        }
    }

    private fun openAndClaimDac(device: UsbDevice) {
        releaseCurrentDac()

        val connection = usbManager.openDevice(device)
        if (connection == null) {
            _state.value = UsbDacState.Error("Gagal membuka koneksi USB ke ${device.productName ?: "DAC"}.")
            return
        }

        var claimedAny = false
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                if (connection.claimInterface(iface, true)) {
                    claimedInterfaces.add(iface)
                    claimedAny = true
                }
            }
        }

        val rawDesc = connection.rawDescriptors
        if (!claimedAny || rawDesc == null) {
            connection.close()
            _state.value = UsbDacState.Error("Gagal mengklaim interface USB Audio atau membaca descriptor.")
            return
        }

        activeConnection = connection
        _state.value = UsbDacState.Ready(
            deviceName = device.productName ?: device.deviceName,
            vendorId = device.vendorId,
            productId = device.productId,
            fileDescriptor = connection.fileDescriptor,
            rawDescriptors = rawDesc
        )
    }

    fun releaseCurrentDac() {
        activeConnection?.let { conn ->
            claimedInterfaces.forEach { iface ->
                runCatching { conn.releaseInterface(iface) }
            }
            runCatching { conn.close() }
        }
        claimedInterfaces.clear()
        activeConnection = null
        _state.value = UsbDacState.Disconnected
    }

    private fun isAudioDevice(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                return true
            }
        }
        return false
    }
}

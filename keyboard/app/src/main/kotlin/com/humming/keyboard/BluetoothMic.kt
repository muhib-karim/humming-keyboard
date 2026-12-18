package com.humming.keyboard

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Build
import android.util.Log

/** Routes dictation through a connected Bluetooth headset mic when enabled. */
object BluetoothMic {
    const val TYPE_BLE_HEADSET = 26
    const val TYPE_BLUETOOTH_SCO = 7
    fun pick(types: List<Int>): Int? = when {
        TYPE_BLE_HEADSET in types -> TYPE_BLE_HEADSET
        TYPE_BLUETOOTH_SCO in types -> TYPE_BLUETOOTH_SCO
        else -> null
    }
    class Route(private val am: AudioManager, val input: AudioDeviceInfo, private val usedSco: Boolean) {
        val label: String = input.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth headset"
        fun attach(rec: AudioRecord) {
            runCatching { rec.setPreferredDevice(input) }
        }

        @Suppress("DEPRECATION")
        fun end() {
            runCatching {
                if (Build.VERSION.SDK_INT >= 31 && !usedSco) {
                    am.clearCommunicationDevice()
                } else {
                    am.stopBluetoothSco()
                    am.isBluetoothScoOn = false
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun begin(ctx: Context): Route? {
        val am = if (Prefs.bluetoothMic(ctx)) ctx.getSystemService(AudioManager::class.java) else null
        val inputs = am?.let {
            runCatching { it.getDevices(AudioManager.GET_DEVICES_INPUTS).toList() }.getOrNull()
        }.orEmpty()
        val input = pick(inputs.map { it.type })?.let { t -> inputs.first { it.type == t } }
        return if (am != null && input != null) {
            runCatching { connect(am, input) }
                .onFailure { Log.w("HUMMING", "HUMMING_BT route failed: ${it.message}") }
                .getOrNull()
        } else {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun connect(am: AudioManager, input: AudioDeviceInfo): Route {
        val connectedBle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val comm = am.availableCommunicationDevices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            }
            comm != null && am.setCommunicationDevice(comm)
        } else {
            false
        }
        return if (connectedBle) {
            Route(am, input, usedSco = false)
        } else {
            am.startBluetoothSco()
            am.isBluetoothScoOn = true
            Route(am, input, usedSco = true)
        }
    }
}

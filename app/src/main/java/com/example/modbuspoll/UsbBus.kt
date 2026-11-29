package com.example.modbuspoll

import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort

/**
 * Shared USB access. An adapter can only be opened by one owner at a time, so the workspace (Connect/Poll tabs)
 * and the Lua environment can each use a *different* adapter at the same time, but never the same one.
 */
interface UsbBus {
    fun listAdapters(): List<UsbSerialDriver>
    /** Asks for USB permission if needed (suspends until answered) and opens the adapter. Throws IOException. */
    suspend fun open(d: UsbSerialDriver, owner: String): UsbSerialPort
    fun release(d: UsbSerialDriver)
}

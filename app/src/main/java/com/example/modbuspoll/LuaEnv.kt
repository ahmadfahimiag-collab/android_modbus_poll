package com.example.modbuspoll

import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort

// ---------------- serial format helpers (shared by Lua and the Script connection panel) ----------------
fun parityChar(p: Int) = when (p) {
    UsbSerialPort.PARITY_ODD -> 'O'; UsbSerialPort.PARITY_EVEN -> 'E'
    UsbSerialPort.PARITY_MARK -> 'M'; UsbSerialPort.PARITY_SPACE -> 'S'; else -> 'N'
}
fun parityOf(s: String) = when (s.trim().uppercase()) {
    "N", "NONE" -> UsbSerialPort.PARITY_NONE; "E", "EVEN" -> UsbSerialPort.PARITY_EVEN
    "O", "ODD" -> UsbSerialPort.PARITY_ODD; "M", "MARK" -> UsbSerialPort.PARITY_MARK
    "S", "SPACE" -> UsbSerialPort.PARITY_SPACE
    else -> throw IllegalArgumentException("parity must be N, E, O, M or S")
}
fun stopStr(s: Int) = when (s) { UsbSerialPort.STOPBITS_1_5 -> "1.5"; UsbSerialPort.STOPBITS_2 -> "2"; else -> "1" }
fun stopOf(d: Double) = when (d) {
    1.0 -> UsbSerialPort.STOPBITS_1; 1.5 -> UsbSerialPort.STOPBITS_1_5; 2.0 -> UsbSerialPort.STOPBITS_2
    else -> throw IllegalArgumentException("stop bits must be 1, 1.5 or 2")
}
fun fmtStr(c: SerialCfg) = "${c.dataBits}${parityChar(c.parity)}${stopStr(c.stopBits)}"
fun parseFormat(s: String, c: SerialCfg): SerialCfg {
    val r = Regex("^([5-8])([NEOMS])(1|1\\.5|2)$").matchEntire(s.trim().uppercase())
        ?: throw IllegalArgumentException("format must look like 8N1, 8E1 or 7O2")
    return c.copy(dataBits = r.groupValues[1].toInt(), parity = parityOf(r.groupValues[2]), stopBits = stopOf(r.groupValues[3].toDouble()))
}
val COMMON_FORMATS = listOf("8N1", "8E1", "8O1", "8N2", "8E2", "8O2", "7E1", "7O1", "7E2", "7O2")

/** Settings of the "Connection" panel in the Script tab: defaults for scripts (saved in the Lua workspace). adapter = "VID:PID" or "" (first). */
data class LuaConnForm(
    val adapter: String = "", val baud: String = "9600", val format: String = "8N1", val id: String = "1",
    val timeout: String = "1000", val retries: String = "1", val delay: String = "5", val rts: Boolean = false
)

/**
 * The Lua environment's own connection and settings. It is independent of the Connect/Poll tabs and can be driven
 * from the Script tab's Connection panel (Connect/Disconnect/Apply) or by scripts (mb.connect, mb.disconnect, ...).
 * A connection opened by a script is closed when the script ends (byScript); one opened from the panel stays open.
 */
class LuaEnv(private val bus: UsbBus, private val onStatus: (String) -> Unit) {
    @Volatile var master: ModbusMaster? = null; private set
    private var drv: UsbSerialDriver? = null
    private var port: UsbSerialPort? = null
    var cfg = SerialCfg(); var timeoutMs = 1000; var retries = 1; var delayMs = 5L
    var rts = false; var defId = 1; var trace = false
    var adapterSel = ""
    var byScript = false
    var cancelHook: () -> Unit = {}
    var traceSink: (String) -> Unit = {}
    val connected: Boolean get() = master != null
    val adapterName: String? get() = drv?.device?.deviceName

    fun listAdapters(): List<UsbSerialDriver> = bus.listAdapters()

    /** Takes all settings from the panel (invalid numbers keep the current value). */
    fun loadFrom(f: LuaConnForm) {
        cfg = try { parseFormat(f.format, cfg.copy(baud = f.baud.trim().toIntOrNull() ?: cfg.baud)) } catch (e: Exception) { cfg }
        timeoutMs = f.timeout.trim().toIntOrNull() ?: timeoutMs
        retries = f.retries.trim().toIntOrNull() ?: retries
        delayMs = f.delay.trim().toLongOrNull() ?: delayMs
        rts = f.rts
        f.id.trim().toIntOrNull()?.takeIf { it in 0..247 }?.let { defId = it }
        adapterSel = f.adapter
    }

    /** The adapter chosen in the panel ("" = first one). */
    fun pickAdapter(list: List<UsbSerialDriver>): UsbSerialDriver {
        val s = adapterSel.trim()
        if (s.isEmpty()) return list[0]
        val id = Regex("[0-9A-Fa-f]{4}:[0-9A-Fa-f]{4}").find(s)?.value
        return list.firstOrNull { id != null && "%04X:%04X".format(it.device.vendorId, it.device.productId).equals(id, true) }
            ?: throw IllegalArgumentException("adapter '$s' not found - check the Connection panel in the Script tab")
    }

    suspend fun connect(d: UsbSerialDriver) {
        val p = bus.open(d, "the Lua environment")
        port = p; drv = d
        try {
            val m = ModbusMaster(p, onTraffic = { tx, b ->
                if (trace) traceSink((if (tx) "TX " else "RX ") + b.joinToString(" ") { "%02X".format(it) })
            })
            m.cancelCheck = { cancelHook() }
            master = m
            applyAll()
        } catch (e: Exception) { close(); throw e }
        status()
    }

    fun applyAll() {
        val m = master ?: return
        m.apply(cfg); m.timeoutMs = timeoutMs; m.retries = retries; m.interFrameMs = delayMs; m.rtsDirection = rts
    }

    fun close() {
        try { port?.close() } catch (_: Exception) {}
        drv?.let { bus.release(it) }
        port = null; drv = null; master = null; byScript = false
        status()
    }

    fun status() = onStatus(
        if (master == null) "Lua env: not connected" else "Lua env: ${chipOf(drv)} ${cfg.baud} ${fmtStr(cfg)} · ID $defId")

    companion object { fun chipOf(d: UsbSerialDriver?) = d?.javaClass?.simpleName?.removeSuffix("SerialDriver") ?: "?" }
}

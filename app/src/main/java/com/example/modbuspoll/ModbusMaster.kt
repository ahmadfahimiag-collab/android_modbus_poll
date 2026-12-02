package com.example.modbuspoll

import com.hoho.android.usbserial.driver.UsbSerialPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SerialCfg(
    val baud: Int = 9600, val dataBits: Int = 8,
    val parity: Int = UsbSerialPort.PARITY_NONE,
    val stopBits: Int = UsbSerialPort.STOPBITS_1
)

data class EventLog(val status: Int, val eventCount: Int, val messageCount: Int, val events: ByteArray)
data class SlaveId(val id: Int, val running: Boolean, val extra: ByteArray)

class ModbusMaster(
    private val port: UsbSerialPort,
    var timeoutMs: Int = 1000,
    var retries: Int = 0,
    var interFrameMs: Long = 5,          // bus silence before TX
    var rtsDirection: Boolean = false,   // RTS toggling for adapters without auto-direction
    var broadcastDelayMs: Long = 100,    // wait after unit-0 broadcast (no response expected)
    var onTraffic: (tx: Boolean, bytes: ByteArray) -> Unit = { _, _ -> }
) {
    private val mutex = Mutex()
    var cfg = SerialCfg(); private set
    var cancelCheck: () -> Unit = {}     // long operations (scan) call this; script engine makes it throw on Stop

    fun apply(c: SerialCfg) { port.setParameters(c.baud, c.dataBits, c.stopBits, c.parity); cfg = c }

    /** Sends request; returns validated payload (empty for broadcast). Throws ModbusException. */
    /** timeout / retriesN override the master defaults for this one call (each poll has its own). */
    suspend fun call(req: ByteArray, timeout: Int? = null, retriesN: Int? = null): ByteArray = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (req[0].toInt() == 0) { send(req); Thread.sleep(broadcastDelayMs); return@withContext ByteArray(0) }
            var last = ModbusException("Timeout", kind = "timeout")
            for (attempt in 0..(retriesN ?: retries)) {
                try { send(req); return@withContext Rtu.parse(req, receive(req, timeout ?: timeoutMs)) }
                catch (e: ModbusException) { last = e; if (e.code >= 0) throw e }
                catch (e: java.io.IOException) { last = ModbusException("USB error: ${e.message}", kind = "usb") }
                catch (e: UnsupportedOperationException) { throw ModbusException("Adapter does not support RTS control - disable the RTS option", kind = "usb") }
            }
            throw last
        }
    }

    private fun send(req: ByteArray) {
        port.purgeHwBuffers(true, true)
        Thread.sleep(interFrameMs)
        if (rtsDirection) port.rts = true
        onTraffic(true, req)
        port.write(req, 500)
        if (rtsDirection) { Thread.sleep(req.size * 11_000L / cfg.baud + 2); port.rts = false }
    }

    private fun receive(req: ByteArray, tmo: Int): ByteArray {
        val buf = ByteArray(300); val tmp = ByteArray(256)
        var n = 0; var need = -1; var lastRx = 0L
        val silence = maxOf(20L, 4 * 11_000L / cfg.baud + 2)
        val end = System.currentTimeMillis() + tmo
        while (System.currentTimeMillis() < end) {
            val r = port.read(tmp, 20)
            val now = System.currentTimeMillis()
            if (r > 0) { if (n + r > buf.size) break; System.arraycopy(tmp, 0, buf, n, r); n += r; lastRx = now }
            need = Rtu.expectedLen(req, buf, n)
            if (need > 0 && n >= need) break
            if (need == -2 && n >= 5 && now - lastRx >= silence) break
        }
        if (n == 0) throw ModbusException("Timeout", kind = "timeout")
        if (need == -1 || (need > 0 && n < need)) { onTraffic(false, buf.copyOf(n)); throw ModbusException("Incomplete frame", kind = "incomplete") }
        val resp = buf.copyOf(if (need > 0) need else n)
        onTraffic(false, resp)
        return resp
    }

    private fun chk(q: Int, max: Int) { if (q !in 1..max) throw ModbusException("Quantity must be 1..$max", kind = "range") }

    // ---------- data access: FC 01 02 03 04 05 06 15 16 ----------
    suspend fun readRegs(u: Int, fc: Int, a: Int, q: Int, tmo: Int? = null, rt: Int? = null): List<Int> { chk(q, 125); return Rtu.regs(call(Rtu.read(u, fc, a, q), tmo, rt)) }
    suspend fun readBits(u: Int, fc: Int, a: Int, q: Int, tmo: Int? = null, rt: Int? = null): List<Boolean> { chk(q, 2000); return Rtu.bits(call(Rtu.read(u, fc, a, q), tmo, rt), q) }
    suspend fun writeReg(u: Int, a: Int, v: Int, tmo: Int? = null, rt: Int? = null) { call(Rtu.writeReg(u, a, v), tmo, rt) }
    suspend fun writeRegs(u: Int, a: Int, v: List<Int>, tmo: Int? = null, rt: Int? = null) { chk(v.size, 123); call(Rtu.writeRegs(u, a, v), tmo, rt) }
    suspend fun writeCoil(u: Int, a: Int, v: Boolean, tmo: Int? = null, rt: Int? = null) { call(Rtu.writeCoil(u, a, v), tmo, rt) }
    suspend fun writeCoils(u: Int, a: Int, v: List<Boolean>, tmo: Int? = null, rt: Int? = null) { chk(v.size, 1968); call(Rtu.writeCoils(u, a, v), tmo, rt) }

    // ---------- FC 07 / 08 / 11 / 12 / 17 ----------
    suspend fun exceptionStatus(u: Int): Int = call(Rtu.frame(u, 7))[0].toInt() and 0xFF

    /** FC08. Returns the data word of the response (echo for sub-function 0). */
    suspend fun diagnostics(u: Int, sub: Int, data: Int = 0): Int {
        val p = call(Rtu.diag(u, sub, data)); return ((p[2].toInt() and 0xFF) shl 8) or (p[3].toInt() and 0xFF)
    }
    suspend fun commEventCounter(u: Int): Pair<Int, Int> {
        val p = Rtu.regs(call(Rtu.frame(u, 11))); return p[0] to p[1]
    }
    suspend fun commEventLog(u: Int): EventLog {
        val p = call(Rtu.frame(u, 12)); val r = Rtu.regs(p.copyOfRange(0, 6))
        return EventLog(r[0], r[1], r[2], p.copyOfRange(6, p.size))
    }
    suspend fun reportSlaveId(u: Int): SlaveId {
        val p = call(Rtu.frame(u, 17))
        return SlaveId(p[0].toInt() and 0xFF, (p[1].toInt() and 0xFF) == 0xFF, p.copyOfRange(2, p.size))
    }

    // ---------- FC 22 / 23 / 24 ----------
    suspend fun maskWrite(u: Int, a: Int, and: Int, or: Int) { call(Rtu.maskWrite(u, a, and, or)) }
    suspend fun readWrite(u: Int, ra: Int, rq: Int, wa: Int, v: List<Int>): List<Int> {
        chk(rq, 125); chk(v.size, 121); return Rtu.regs(call(Rtu.readWrite(u, ra, rq, wa, v)))
    }
    suspend fun readFifo(u: Int, a: Int): List<Int> { val p = call(Rtu.fifo(u, a)); return Rtu.regs(p.copyOfRange(4, p.size)) }

    // ---------- FC 43 / 14 : Read Device Identification (follows "more" automatically) ----------
    suspend fun readDeviceId(u: Int, code: Int = 1, obj: Int = 0): Map<Int, String> {
        val out = linkedMapOf<Int, String>(); var next = obj
        do {
            val p = call(Rtu.deviceId(u, code, next))
            val more = p[3].toInt() and 0xFF; next = p[4].toInt() and 0xFF
            val cnt = p[5].toInt() and 0xFF; var i = 6
            repeat(cnt) {
                val id = p[i].toInt() and 0xFF; val len = p[i + 1].toInt() and 0xFF
                out[id] = String(p, i + 2, len, Charsets.ISO_8859_1); i += 2 + len
            }
        } while (more == 0xFF)
        return out
    }

    /** Any function code, including custom/vendor ones (FC 20/21 file records, 65-72, 100-110...). */
    suspend fun raw(u: Int, fc: Int, data: ByteArray): ByteArray = call(Rtu.frame(u, fc, data))

    /** Finds responding slave IDs (any reply, including exception, counts as present). */
    suspend fun scan(range: IntRange, perTimeoutMs: Int = 150): List<Int> {
        val oldT = timeoutMs; val oldR = retries; timeoutMs = perTimeoutMs; retries = 0
        val found = mutableListOf<Int>()
        try {
            for (id in range) {
                cancelCheck()
                try { call(Rtu.read(id, 3, 0, 1)); found += id } catch (e: ModbusException) { if (e.code >= 0) found += id }
            }
        } finally { timeoutMs = oldT; retries = oldR }
        return found
    }
}

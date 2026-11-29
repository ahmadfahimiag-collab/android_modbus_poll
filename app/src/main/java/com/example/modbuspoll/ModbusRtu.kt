package com.example.modbuspoll

/** code >= 0 → Modbus exception code returned by the slave; -1 → transport/timeout/CRC error */
class ModbusException(msg: String, val code: Int = -1, val kind: String = if (code >= 0) "exception" else "error") : Exception(msg)

object Rtu {
    fun crc16(b: ByteArray, len: Int = b.size): Int {
        var crc = 0xFFFF
        for (i in 0 until len) {
            crc = crc xor (b[i].toInt() and 0xFF)
            repeat(8) { crc = if ((crc and 1) != 0) (crc ushr 1) xor 0xA001 else crc ushr 1 }
        }
        return crc
    }

    private fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
    private fun regBytes(v: List<Int>) = v.flatMap { listOf((it shr 8).toByte(), it.toByte()) }.toByteArray()

    /** Generic RTU frame: unit + fc + data + CRC. Any function code (incl. custom) can be built with this. */
    fun frame(u: Int, fc: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val p = byteArrayOf(u.toByte(), fc.toByte()) + data
        val c = crc16(p)
        return p + byteArrayOf((c and 0xFF).toByte(), (c ushr 8).toByte())
    }

    fun read(u: Int, fc: Int, addr: Int, qty: Int) = frame(u, fc, u16(addr) + u16(qty))                 // 01 02 03 04
    fun writeCoil(u: Int, addr: Int, on: Boolean) = frame(u, 5, u16(addr) + byteArrayOf(if (on) 0xFF.toByte() else 0, 0)) // 05
    fun writeReg(u: Int, addr: Int, v: Int) = frame(u, 6, u16(addr) + u16(v))                           // 06
    fun writeRegs(u: Int, addr: Int, v: List<Int>) =                                                    // 16
        frame(u, 16, u16(addr) + u16(v.size) + byteArrayOf((v.size * 2).toByte()) + regBytes(v))
    fun writeCoils(u: Int, addr: Int, v: List<Boolean>): ByteArray {                                    // 15
        val bc = (v.size + 7) / 8
        val d = ByteArray(bc)
        v.forEachIndexed { i, b -> if (b) d[i / 8] = (d[i / 8].toInt() or (1 shl (i % 8))).toByte() }
        return frame(u, 15, u16(addr) + u16(v.size) + byteArrayOf(bc.toByte()) + d)
    }
    fun diag(u: Int, sub: Int, data: Int) = frame(u, 8, u16(sub) + u16(data))                           // 08
    fun maskWrite(u: Int, addr: Int, and: Int, or: Int) = frame(u, 22, u16(addr) + u16(and) + u16(or))  // 22
    fun readWrite(u: Int, ra: Int, rq: Int, wa: Int, v: List<Int>) =                                    // 23
        frame(u, 23, u16(ra) + u16(rq) + u16(wa) + u16(v.size) + byteArrayOf((v.size * 2).toByte()) + regBytes(v))
    fun fifo(u: Int, addr: Int) = frame(u, 24, u16(addr))                                               // 24
    fun deviceId(u: Int, code: Int, obj: Int) = frame(u, 43, byteArrayOf(0x0E, code.toByte(), obj.toByte())) // 43/14
    // 07, 11, 12, 17 : frame(u, fc)

    /**
     * Expected total response length once enough bytes are known.
     * -1 = need more bytes to decide, -2 = variable length (terminate on line silence + CRC).
     */
    fun expectedLen(req: ByteArray, buf: ByteArray, n: Int): Int {
        if (n < 2) return -1
        val fc = buf[1].toInt() and 0xFF
        if ((fc and 0x80) != 0) return 5
        fun b(i: Int) = buf[i].toInt() and 0xFF
        return when (fc) {
            1, 2, 3, 4, 12, 17, 20, 23 -> if (n >= 3) 5 + b(2) else -1
            24 -> if (n >= 4) 6 + ((b(2) shl 8) or b(3)) else -1
            5, 6, 15, 16, 8, 11 -> 8
            7 -> 5
            22 -> 10
            21 -> req.size
            else -> -2 // 43 and custom function codes
        }
    }

    private val exNames = mapOf(1 to "Illegal Function", 2 to "Illegal Data Address", 3 to "Illegal Data Value",
        4 to "Slave Device Failure", 5 to "Acknowledge", 6 to "Slave Device Busy", 7 to "Negative Acknowledge",
        8 to "Memory Parity Error", 10 to "Gateway Path Unavailable", 11 to "Gateway Target Failed to Respond")

    /** Validates CRC/unit/FC. Returns payload: after byte-count for FC 1,2,3,4,12,17,20,23; otherwise right after FC. */
    fun parse(req: ByteArray, resp: ByteArray): ByteArray {
        val n = resp.size
        if (n < 5) throw ModbusException("Frame too short", kind = "incomplete")
        val c = crc16(resp, n - 2)
        if (resp[n - 2] != (c and 0xFF).toByte() || resp[n - 1] != (c ushr 8).toByte()) throw ModbusException("CRC error", kind = "crc")
        if (req[0].toInt() != 0 && resp[0] != req[0]) throw ModbusException("Unit ID mismatch", kind = "mismatch")
        val fc = resp[1].toInt() and 0xFF
        if ((fc and 0x80) != 0) {
            val ec = resp[2].toInt() and 0xFF
            throw ModbusException("Modbus exception $ec (${exNames[ec] ?: "?"})", ec)
        }
        if (fc != (req[1].toInt() and 0xFF)) throw ModbusException("FC mismatch", kind = "mismatch")
        return when (fc) {
            1, 2, 3, 4, 12, 17, 20, 23 -> resp.copyOfRange(3, n - 2)
            else -> resp.copyOfRange(2, n - 2)
        }
    }

    fun regs(d: ByteArray) = List(d.size / 2) { ((d[2 * it].toInt() and 0xFF) shl 8) or (d[2 * it + 1].toInt() and 0xFF) }
    fun bits(d: ByteArray, qty: Int) = List(qty) { ((d[it / 8].toInt() shr (it % 8)) and 1) == 1 }
}

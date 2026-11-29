package com.example.modbuspoll

import com.hoho.android.usbserial.driver.UsbSerialPort
import kotlinx.coroutines.delay

/**
 * Tiny line-based DSL. Addresses are zero-based with a type prefix: h:=holding(FC3) i:=input(FC4) c:=coil(FC1) d:=discrete(FC2)
 *
 *   unit 1
 *   serial 19200 8 N 1
 *   retries 2
 *   timeout 800
 *   write h:10 = 7            (FC6)   | write h:10 = 1,2,3 (FC16) | write c:5 = 1 (FC5)
 *   read h:10 [qty]           (result printed)
 *   expect h:10 = 7           (read + compare, aborts script on mismatch)
 *   delay 500
 *   log any text
 *   # comment
 */
class ScriptRunner(private val m: ModbusMaster, private val log: (String) -> Unit) {
    private var unit = 1

    suspend fun run(script: String): Boolean {
        script.lines().forEachIndexed { i, raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachIndexed
            try { exec(line) } catch (e: Exception) {
                log("✗ line ${i + 1} '$line': ${e.message}"); return false
            }
        }
        log("✓ script finished"); return true
    }

    private fun parseAddr(s: String): Pair<Char, Int> {
        val (t, a) = s.split(":"); return t[0].lowercaseChar() to a.toInt()
    }
    private fun fcOf(t: Char) = when (t) { 'c' -> 1; 'd' -> 2; 'h' -> 3; 'i' -> 4; else -> error("bad type $t") }

    private suspend fun exec(line: String) {
        val p = line.split(Regex("\\s+"), limit = 2)
        val arg = p.getOrElse(1) { "" }
        when (p[0].lowercase()) {
            "unit" -> unit = arg.toInt()
            "retries" -> m.retries = arg.toInt()
            "timeout" -> m.timeoutMs = arg.toInt()
            "delay" -> delay(arg.toLong())
            "log" -> log(arg)
            "serial" -> {
                val a = arg.split(Regex("\\s+"))
                val par = when (a[2].uppercase()) { "E" -> UsbSerialPort.PARITY_EVEN; "O" -> UsbSerialPort.PARITY_ODD; else -> UsbSerialPort.PARITY_NONE }
                val sb = when (a[3]) { "2" -> UsbSerialPort.STOPBITS_2; else -> UsbSerialPort.STOPBITS_1 }
                m.apply(SerialCfg(a[0].toInt(), a[1].toInt(), par, sb)); log("serial → $arg")
            }
            "write" -> {
                val (l, r) = arg.split("=").map { it.trim() }
                val (t, a) = parseAddr(l)
                val vals = r.split(",").map { it.trim().toInt() }
                when {
                    t == 'c' -> m.writeCoil(unit, a, vals[0] != 0)
                    vals.size == 1 -> m.writeReg(unit, a, vals[0])
                    else -> m.writeRegs(unit, a, vals)
                }
                log("W unit=$unit $l = $r")
            }
            "read" -> {
                val a = arg.split(Regex("\\s+")); val (t, ad) = parseAddr(a[0]); val q = a.getOrNull(1)?.toInt() ?: 1
                val v = if (t == 'c' || t == 'd') m.readBits(unit, fcOf(t), ad, q).map { if (it) 1 else 0 } else m.readRegs(unit, fcOf(t), ad, q)
                log("R unit=$unit ${a[0]} → $v")
            }
            "expect" -> {
                val (l, r) = arg.split("=").map { it.trim() }
                val (t, ad) = parseAddr(l); val exp = r.split(",").map { it.trim().toInt() }
                val v = if (t == 'c' || t == 'd') m.readBits(unit, fcOf(t), ad, exp.size).map { if (it) 1 else 0 } else m.readRegs(unit, fcOf(t), ad, exp.size)
                if (v != exp) error("expected $exp got $v")
                log("✓ expect $l = $r")
            }
            else -> error("unknown command '${p[0]}'")
        }
    }
}

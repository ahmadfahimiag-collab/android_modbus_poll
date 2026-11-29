package com.example.modbuspoll

import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.luaj.vm2.Globals
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaString
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.Varargs
import org.luaj.vm2.lib.VarArgFunction
import org.luaj.vm2.lib.ZeroArgFunction
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.IOException
import kotlin.math.abs

/**
 * Lua environment (LuaJ). It is completely separate from the Connect/Poll tabs: the script opens its own
 * connection with mb.connect{...}, has its own serial settings, slave ID, timeouts and trace, and the adapter
 * is released when the script ends. See README.md.
 *
 * ask: shows a dialog on the UI and returns the typed text (null = cancelled).
 */
class LuaScript(
    private val env: LuaEnv,
    private val log: (String) -> Unit,
    private val ask: suspend (prompt: String, default: String) -> String?,
    private val askForm: suspend (title: String, message: String, fields: List<FormField>) -> Map<String, String>?,
    private val store: SettingsStore,
    private val scriptKey: String,
    private val panel: () -> LuaConnForm
) {
    @Volatile private var stopped = false
    fun stop() { stopped = true }
    private fun check() { if (stopped) throw LuaError("script stopped by user") }
    private fun <T> bl(f: suspend () -> T): T = runBlocking { f() }

    // The connection lives in LuaEnv: it can also be opened from the Script tab's Connection panel (graphical settings).
    private var cfg: SerialCfg get() = env.cfg; set(v) { env.cfg = v }
    private var timeoutMs: Int get() = env.timeoutMs; set(v) { env.timeoutMs = v }
    private var retries: Int get() = env.retries; set(v) { env.retries = v }
    private var delayMs: Long get() = env.delayMs; set(v) { env.delayMs = v }
    private var rts: Boolean get() = env.rts; set(v) { env.rts = v }
    private var defId: Int get() = env.defId; set(v) { env.defId = v }
    private var trace: Boolean get() = env.trace; set(v) { env.trace = v }
    private val mm: ModbusMaster? get() = env.master
    private val m: ModbusMaster
        get() = env.master ?: throw LuaError(errTable("notconnected", -1, "not connected - call mb.connect() or use the Connection panel"))
    private fun chipOf(d: UsbSerialDriver?) = LuaEnv.chipOf(d)
    private fun status() = env.status()
    private fun closeSession() = env.close()
    private fun applyAll() = env.applyAll()

    private fun setId(n: Int) { if (n !in 0..247) throw IllegalArgumentException("slave ID must be 0..247"); defId = n }

    /** keys: baud data parity stop format timeout retries delay rts id (or unit) */
    private fun readOpts(t: LuaTable) {
        var c = cfg
        t.get("baud").let { if (!it.isnil()) c = c.copy(baud = it.checkint()) }
        t.get("data").let { if (!it.isnil()) c = c.copy(dataBits = it.checkint()) }
        t.get("parity").let { if (!it.isnil()) c = c.copy(parity = parityOf(it.tojstring())) }
        t.get("stop").let { if (!it.isnil()) c = c.copy(stopBits = stopOf(it.todouble())) }
        t.get("format").let { if (!it.isnil()) c = parseFormat(it.tojstring(), c) }
        cfg = c
        timeoutMs = t.get("timeout").optint(timeoutMs)
        retries = t.get("retries").optint(retries)
        delayMs = t.get("delay").optlong(delayMs)
        rts = t.get("rts").optboolean(rts)
        val id = if (!t.get("id").isnil()) t.get("id") else t.get("unit")
        if (!id.isnil()) setId(id.checkint())
    }

    /** Graphical "Script settings" dialog. Last values are remembered per script. Returns null if cancelled. */
    private fun form(storeKey: String, title: String, message: String, fields: List<FormField>, remember: Boolean = true): Map<String, String>? {
        val saved = if (remember) store.loadSettings("$scriptKey:$storeKey") else emptyMap()
        val withDefaults = fields.map { f ->
            val sv = saved[f.key]
            if (sv != null && (f.type != "choice" || sv in f.options)) f.copy(default = sv) else f
        }
        val r = bl { askForm(title, message, withDefaults) } ?: return null
        if (remember) store.saveSettings("$scriptKey:$storeKey", r)
        return r
    }

    private fun parseField(v: LuaValue): FormField {
        if (!v.istable()) throw IllegalArgumentException("each field must be a table like {key=\"id\", label=\"Slave ID\", type=\"number\", default=1}")
        val key = v.get("key").checkjstring()
        val type = v.get("type").optjstring("text").lowercase()
        if (type !in listOf("text", "number", "bool", "choice")) throw IllegalArgumentException("field type must be text, number, bool or choice")
        val opts = v.get("options").let { o -> if (o.istable()) (1..o.length()).map { o.get(it).tojstring() } else emptyList() }
        val dv = v.get("default")
        var def = if (dv.isnil()) "" else if (dv.isboolean()) dv.toboolean().toString() else dv.tojstring()
        if (type == "choice" && def.isEmpty() && opts.isNotEmpty()) def = opts[0]
        if (type == "bool" && def.isEmpty()) def = "false"
        return FormField(key, v.get("label").optjstring(key), type, def, opts)
    }

    private fun pick(list: List<UsbSerialDriver>, sel: LuaValue): UsbSerialDriver {
        if (sel.isnil()) return list[0]
        if (sel.type() == LuaValue.TNUMBER)
            return list.getOrNull(sel.toint() - 1) ?: throw IllegalArgumentException("no adapter with index ${sel.toint()} (see mb.devices())")
        val s = sel.tojstring().trim()
        return list.firstOrNull { "%04X:%04X".format(it.device.vendorId, it.device.productId).equals(s, true) || it.device.deviceName.contains(s, true) }
            ?: throw IllegalArgumentException("no adapter matches '$s' (see mb.devices())")
    }

    suspend fun run(code: String): Boolean = withContext(Dispatchers.Default) {
        stopped = false
        env.cancelHook = { check() }
        env.traceSink = { log(it) }
        if (!env.connected) env.loadFrom(panel())      // a script starts from the Connection panel settings
        env.status()
        try {
            val g = JsePlatform.debugGlobals()
            for (k in listOf("io", "luajava", "dofile", "loadfile")) g.set(k, LuaValue.NIL)
            val os = g.get("os")
            for (k in listOf("execute", "remove", "rename", "exit", "getenv", "tmpname")) os.set(k, LuaValue.NIL)
            install(g)
            g.load(LUA_PRELUDE, "=prelude").call()
            g.set("__hook", object : ZeroArgFunction() {
                override fun call(): LuaValue { check(); return LuaValue.NIL }
            })
            try { g.load("debug.sethook(__hook, '', 1000)", "=init").call() }
            catch (e: Exception) { log("warning: cannot interrupt tight loops (${e.message})") }
            g.load(code, "=script").call()
            log("✓ script finished"); true
        } catch (e: LuaError) { log("✗ ${describe(e)}"); false }
        catch (e: Exception) { log("✗ $e"); false }
        finally {
            env.cancelHook = {}; env.traceSink = {}
            if (env.connected && env.byScript) { env.close(); log("Lua env: adapter released") }
            env.status()
        }
    }

    // ---------------- conversions ----------------
    private fun lv(x: Any): LuaValue = when (x) {
        is Boolean -> LuaValue.valueOf(x)
        is Int -> LuaValue.valueOf(x)
        is Long -> if (x in Int.MIN_VALUE..Int.MAX_VALUE) LuaValue.valueOf(x.toInt()) else LuaValue.valueOf(x.toDouble())
        is Double -> LuaValue.valueOf(x)
        is Float -> LuaValue.valueOf(x.toDouble())
        else -> LuaValue.valueOf(x.toString())
    }
    private fun tbl(l: List<Any>): LuaTable { val t = LuaTable(); l.forEachIndexed { i, x -> t.set(i + 1, lv(x)) }; return t }
    private fun bytesT(b: ByteArray) = tbl(b.map { it.toInt() and 0xFF })
    private fun kv(v: LuaValue): Any = when {
        v.isboolean() -> v.toboolean()
        v.type() == LuaValue.TNUMBER -> if (v.isint()) v.toint().toLong() else if (v.islong()) v.tolong() else v.todouble()
        else -> v.tojstring()
    }
    private fun values(v: LuaValue): List<Any> = if (v.istable()) (1..v.length()).map { kv(v.get(it)) } else listOf(kv(v))
    private fun toBytes(v: LuaValue) = ByteArray(v.length()) { v.get(it + 1).toint().toByte() }
    private fun asBool(z: Any) = z == true || (z is Number && z.toDouble() != 0.0)
    private fun same(x: Any, y: Any): Boolean = when {
        x is Boolean || y is Boolean -> asBool(x) == asBool(y)
        x is Number && y is Number -> abs(x.toDouble() - y.toDouble()) <= 1e-6 * maxOf(1.0, abs(y.toDouble()))
        else -> x.toString().trim().equals(y.toString().trim(), true)
    }

    /**
     * Argument layout: ([unit], [area], addr, ...). If the first argument is a string it is the area and the
     * unit is the ID chosen with mb.id() / mb.connect{id=}; if the area is omitted too, holding registers are used.
     */
    private class Pos(a: Varargs, defUnit: Int) {
        private val noUnit = a.arg(1) is LuaString
        val unit = if (noUnit) defUnit else a.checkint(1)
        private val s = if (noUnit) 1 else 2
        private val hasArea = a.arg(s) is LuaString
        val area: Char = if (hasArea) a.checkjstring(s).trim().lowercase().first() else 'h'
        val base = if (hasArea) s + 1 else s
        val addr = a.checkint(base)
    }

    private fun doRead(p: Pos, q: Int, t: DType, o: Order): List<Any> = when (p.area) {
        'c', 'd' -> bl { m.readBits(p.unit, if (p.area == 'c') 1 else 2, p.addr, q) }
        'h', 'i' -> {
            val n = if (t == DType.STR) (q + 1) / 2 else q * t.regs
            Codec.decode(bl { m.readRegs(p.unit, if (p.area == 'h') 3 else 4, p.addr, n) }, t, o)
        }
        else -> throw LuaError("unknown area '${p.area}' (h, i, c, d)")
    }

    private fun doWrite(a: Varargs, force: Boolean) {
        val p = Pos(a, defId)
        val vals = values(a.arg(p.base + 1))
        val t = DType.parse(a.optjstring(p.base + 2, null)); val o = Order.parse(a.optjstring(p.base + 3, null))
        when (p.area) {
            'c' -> {
                val bits = vals.map { asBool(it) }
                if (bits.size == 1 && !force) bl { m.writeCoil(p.unit, p.addr, bits[0]) } else bl { m.writeCoils(p.unit, p.addr, bits) }
            }
            'h' -> {
                val regs = Codec.encode(vals, t, o)
                if (regs.size == 1 && !force) bl { m.writeReg(p.unit, p.addr, regs[0]) } else bl { m.writeRegs(p.unit, p.addr, regs) }
            }
            else -> throw LuaError("area '${p.area}' is read-only (writable: h, c)")
        }
    }

    // ---- structured errors: {kind=, code=, msg=}; tostring()/".." give msg ----
    private val errMeta: LuaTable by lazy {
        val mt = LuaTable()
        fun s(v: LuaValue) = if (v.istable()) v.get("msg").tojstring() else v.tojstring()
        mt.set("__tostring", vf { a -> LuaValue.valueOf(s(a.arg1())) })
        mt.set("__concat", vf { a -> LuaValue.valueOf(s(a.arg(1)) + s(a.arg(2))) })
        mt
    }
    private fun errTable(kind: String, code: Int, msg: String): LuaTable {
        val t = LuaTable()
        t.set("kind", LuaValue.valueOf(kind)); t.set("msg", LuaValue.valueOf(msg))
        if (code >= 0) t.set("code", LuaValue.valueOf(code))
        t.setmetatable(errMeta); return t
    }
    private fun describe(e: LuaError): String {
        val mo = e.messageObject
        return if (mo != null && mo.istable()) mo.get("msg").let { if (it.isnil()) "error object" else it.tojstring() } else e.message ?: "error"
    }

    private fun vf(f: (Varargs) -> Varargs): LuaValue = object : VarArgFunction() {
        override fun invoke(a: Varargs): Varargs = f(a)
    }

    private fun install(g: Globals) {
        val mb = LuaTable()
        fun defOn(t: LuaTable, name: String, f: (Varargs) -> Varargs) {
            t.set(name, vf { a ->
                check()
                try { f(a) } catch (e: LuaError) { throw e }
                catch (e: ModbusException) { throw LuaError(errTable(e.kind, e.code, e.message ?: "error")) }
                catch (e: IOException) { throw LuaError(errTable("usb", -1, e.message ?: "USB error")) }
                catch (e: Exception) { throw LuaError(e.message ?: e.toString()) }
            })
        }
        fun def(name: String, f: (Varargs) -> Varargs) = defOn(mb, name, f)

        // ---- connection control (own environment) ----
        def("devices") { _ ->
            val t = LuaTable()
            env.listAdapters().forEachIndexed { i, d ->
                val e = LuaTable()
                e.set("index", LuaValue.valueOf(i + 1)); e.set("chip", LuaValue.valueOf(chipOf(d)))
                e.set("name", LuaValue.valueOf(d.device.deviceName))
                e.set("id", LuaValue.valueOf("%04X:%04X".format(d.device.vendorId, d.device.productId)))
                t.set(i + 1, e)
            }
            t
        }
        // mb.connect() uses the Connection panel settings; mb.connect{...} overrides single keys; an existing connection is kept
        def("connect") { a ->
            val o = a.arg(1)
            if (o.istable()) readOpts(o.checktable()) else if (o.type() == LuaValue.TNUMBER) cfg = cfg.copy(baud = o.toint())
            if (env.connected) {
                if (o.istable() && !o.get("device").isnil()) throw IllegalStateException("already connected - call mb.disconnect() first to change the adapter")
                applyAll(); status(); return@def LuaValue.TRUE
            }
            val list = env.listAdapters()
            if (list.isEmpty()) throw LuaError(errTable("nodevice", -1, "no USB-serial adapter found"))
            val d = if (o.istable() && !o.get("device").isnil()) pick(list, o.get("device")) else env.pickAdapter(list)
            bl { env.connect(d) }
            env.byScript = true
            LuaValue.TRUE
        }
        def("disconnect") { _ -> closeSession(); LuaValue.NONE }
        def("connected") { _ -> LuaValue.valueOf(mm != null) }
        def("baud") { a -> cfg = cfg.copy(baud = a.checkint(1)); applyAll(); status(); LuaValue.NONE }
        def("format") { a -> cfg = parseFormat(a.checkjstring(1), cfg); applyAll(); status(); LuaValue.NONE }
        def("id") { a -> if (a.narg() == 0) LuaValue.valueOf(defId) else { setId(a.checkint(1)); status(); LuaValue.NONE } }
        def("config") { a -> readOpts(a.checktable(1)); applyAll(); status(); LuaValue.NONE }
        def("trace") { a -> trace = a.optboolean(1, true); LuaValue.NONE }
        def("settings") { _ ->
            val t = LuaTable()
            t.set("baud", LuaValue.valueOf(cfg.baud)); t.set("data", LuaValue.valueOf(cfg.dataBits))
            t.set("parity", LuaValue.valueOf(parityChar(cfg.parity).toString())); t.set("stop", LuaValue.valueOf(stopStr(cfg.stopBits)))
            t.set("format", LuaValue.valueOf(fmtStr(cfg))); t.set("timeout", LuaValue.valueOf(timeoutMs))
            t.set("retries", LuaValue.valueOf(retries)); t.set("delay", LuaValue.valueOf(delayMs.toInt()))
            t.set("rts", LuaValue.valueOf(rts)); t.set("id", LuaValue.valueOf(defId)); t.set("connected", LuaValue.valueOf(mm != null))
            t
        }

        // ---- data access (FC 01 02 03 04 05 06 15 16) ----
        def("read") { a ->
            val p = Pos(a, defId); val q = a.checkint(p.base + 1)
            tbl(doRead(p, q, DType.parse(a.optjstring(p.base + 2, null)), Order.parse(a.optjstring(p.base + 3, null))))
        }
        def("write") { a -> doWrite(a, false); LuaValue.NONE }
        def("write_multi") { a -> doWrite(a, true); LuaValue.NONE }   // force FC15 / FC16
        def("expect") { a ->
            val p = Pos(a, defId); val exp = values(a.arg(p.base + 1))
            val t = DType.parse(a.optjstring(p.base + 2, null)); val o = Order.parse(a.optjstring(p.base + 3, null))
            val q = if (t == DType.STR) exp[0].toString().length else exp.size
            val got = doRead(p, q, t, o)
            val ok = got.size >= exp.size && exp.indices.all { same(got[it], exp[it]) }
            if (!ok) throw LuaError("expect failed: wanted $exp, got $got")
            LuaValue.TRUE
        }

        // ---- other function codes (unit may be omitted where it is the only/first argument) ----
        def("exception_status") { a -> lv(bl { m.exceptionStatus(a.optint(1, defId)) }) }                   // FC07
        def("diag") { a -> lv(bl { m.diagnostics(a.checkint(1), a.checkint(2), a.optint(3, 0)) }) }         // FC08
        def("event_counter") { a ->                                                                          // FC11
            val (s, c) = bl { m.commEventCounter(a.optint(1, defId)) }; LuaValue.varargsOf(lv(s), lv(c))
        }
        def("event_log") { a ->                                                                              // FC12
            val e = bl { m.commEventLog(a.optint(1, defId)) }; val t = LuaTable()
            t.set("status", lv(e.status)); t.set("count", lv(e.eventCount)); t.set("messages", lv(e.messageCount))
            t.set("events", bytesT(e.events)); t
        }
        def("slave_id") { a ->                                                                               // FC17
            val s = bl { m.reportSlaveId(a.optint(1, defId)) }; val t = LuaTable()
            t.set("id", lv(s.id)); t.set("running", lv(s.running)); t.set("extra", bytesT(s.extra)); t
        }
        def("mask_write") { a -> bl { m.maskWrite(a.checkint(1), a.checkint(2), a.checkint(3), a.checkint(4)) }; LuaValue.NONE } // FC22
        def("read_write") { a ->                                                                             // FC23
            tbl(bl { m.readWrite(a.checkint(1), a.checkint(2), a.checkint(3), a.checkint(4), values(a.arg(5)).map { (it as Number).toInt() }) })
        }
        def("fifo") { a -> tbl(bl { m.readFifo(a.checkint(1), a.checkint(2)) }) }                           // FC24
        def("device_id") { a ->                                                                              // FC43/14
            val r = bl { m.readDeviceId(a.optint(1, defId), a.optint(2, 1), a.optint(3, 0)) }
            val t = LuaTable(); r.forEach { (k, v) -> t.set(k, LuaValue.valueOf(v)) }; t
        }
        def("raw") { a -> bytesT(bl { m.raw(a.checkint(1), a.checkint(2), toBytes(a.arg(3))) }) }           // any FC
        def("scan") { a -> tbl(bl { m.scan(a.optint(1, 1)..a.optint(2, 247), a.optint(3, 150)) }) }

        // mb.try(fn, ...) -> status, value   status: "ok" | "timeout" | "exception" | "crc" | "incomplete" | "mismatch" | "usb" | "range" | "notconnected" | "nodevice" | "error"
        // on "ok" value = whatever fn returned; otherwise value = error table {kind, code, msg}
        mb.set("try", vf { a ->
            check()
            try {
                LuaValue.varargsOf(LuaValue.valueOf("ok"), a.arg1().invoke(a.subargs(2)))
            } catch (e: LuaError) {
                if (stopped) throw e
                val mo = e.messageObject
                val t = if (mo != null && mo.istable()) mo else errTable("error", -1, e.message ?: "error")
                val k = t.get("kind")
                LuaValue.varargsOf(if (k.isnil()) LuaValue.valueOf("error") else k, t)
            }
        })

        // ---- utilities ----
        def("crc16") { a -> lv(Rtu.crc16(toBytes(a.arg(1)))) }
        def("hex") { a -> LuaValue.valueOf(toBytes(a.arg(1)).joinToString(" ") { "%02X".format(it) }) }
        g.set("mb", mb)

        // ---- ui.*: graphical dialogs ("Script settings") ----
        val ui = LuaTable()
        // ui.form(title, {{key=, label=, type="text"|"number"|"bool"|"choice", default=, options={}}, ...}, {remember=true}) -> table | nil (cancelled)
        defOn(ui, "form") { a ->
            val title = a.checkjstring(1)
            val spec = a.checktable(2)
            val fields = (1..spec.length()).map { parseField(spec.get(it)) }
            val opts = a.arg(3)
            val remember = if (opts.istable()) opts.get("remember").optboolean(true) else true
            val r = form("form:$title", title, "", fields, remember) ?: return@defOn LuaValue.NIL
            val t = LuaTable()
            fields.forEach { f ->
                val v = r[f.key] ?: f.default
                when (f.type) {
                    "number" -> v.trim().toDoubleOrNull()?.let { n -> t.set(f.key, if (n == Math.floor(n) && abs(n) < 1e15) lv(n.toLong()) else lv(n)) }
                    "bool" -> t.set(f.key, LuaValue.valueOf(v == "true"))
                    else -> t.set(f.key, LuaValue.valueOf(v))
                }
            }
            t
        }
        defOn(ui, "message") { a -> bl { askForm("Script", a.checkjstring(1), emptyList()) }; LuaValue.NONE }
        defOn(ui, "confirm") { a -> LuaValue.valueOf(bl { askForm("Script", a.checkjstring(1), emptyList()) } != null) }
        g.set("ui", ui)

        g.set("print", vf { a ->
            log((1..a.narg()).joinToString("\t") { a.arg(it).tojstring() }); LuaValue.NONE
        })
        g.set("sleep", vf { a ->
            var left = a.checklong(1)
            while (left > 0) { check(); val s = minOf(left, 50L); Thread.sleep(s); left -= s }
            LuaValue.NONE
        })
        g.set("now", vf { LuaValue.valueOf(System.currentTimeMillis().toDouble()) })
        g.set("input", vf { a ->
            val r = bl { ask(a.optjstring(1, ""), a.optjstring(2, "")) }
            check()
            if (r == null) LuaValue.NIL else LuaValue.valueOf(r)
        })
    }
}

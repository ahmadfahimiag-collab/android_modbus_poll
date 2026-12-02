package com.example.modbuspoll

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import org.json.JSONObject
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Settings(val cfg: SerialCfg, val timeout: Int, val retries: Int, val delay: Long, val rts: Boolean)
data class ConnForm(val baud: String = "9600", val data: String = "8", val parity: String = "N", val stop: String = "1",
                    val timeout: String = "1000", val retries: String = "1", val delay: String = "5", val rts: Boolean = false)
data class PollForm(val unit: String = "1", val fc: String = "3 - Holding regs", val addr: String = "0", val qty: String = "10",
                    val interval: String = "1000", val base1: Boolean = false, val type: String = "U16", val order: String = "ABCD",
                    val timeout: String = "1000", val retries: String = "0")
const val SAMPLE_SCRIPT = """-- The Lua environment has its own connection (separate from the Connect/Poll tabs). See README.md
mb.connect{ baud = 9600, format = "8N1", id = 1 }
local v = mb.read("h", 0, 2)          -- uses the selected ID (1)
print("regs:", v[1], v[2])
mb.disconnect()
"""

data class PollItem(val id: Int, val name: String, val form: PollForm)
data class WriteForm(val unit: String = "1", val fc: String = "06 · Write single register", val addr: String = "0", val values: String = "",
                     val type: String = "U16", val order: String = "ABCD", val base1: Boolean = false,
                     val timeout: String = "1000", val closeOnOk: Boolean = false)
val WRITE_FCS = listOf("05 · Write single coil", "06 · Write single register", "15 · Write multiple coils", "16 · Write multiple registers")

fun PollForm.toDef() = PollDef(
    unit.toIntOrNull() ?: 1, fc.first().digitToInt(), ((addr.toIntOrNull() ?: 0) - (if (base1) 1 else 0)).coerceAtLeast(0),
    qty.toIntOrNull() ?: 10, (interval.toLongOrNull() ?: 1000L).coerceAtLeast(20L), DType.valueOf(type), Order.valueOf(order),
    timeout.trim().toIntOrNull()?.coerceAtLeast(50) ?: 1000, retries.trim().toIntOrNull()?.coerceIn(0, 5) ?: 0)

data class AskReq(val prompt: String, val default: String, val result: CompletableDeferred<String?>)

class MainViewModel(private val app: Application) : AndroidViewModel(app), UsbBus, SettingsStore {
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val ACTION_PERM = "com.example.modbuspoll.USB_PERMISSION"

    val devices = MutableStateFlow<List<UsbSerialDriver>>(emptyList())
    val status = MutableStateFlow("Disconnected")
    val connected = MutableStateFlow(false)
    val traffic = MutableStateFlow<List<String>>(emptyList())
    val trafficPaused = MutableStateFlow(false)
    val scriptLog = MutableStateFlow<List<String>>(emptyList())
    val scriptRunning = MutableStateFlow(false)
    val ask = MutableStateFlow<AskReq?>(null)
    val note = MutableStateFlow("")
    val scriptNote = MutableStateFlow("")                     // messages about the Lua workspace
    val form = MutableStateFlow<FormReq?>(null)               // graphical dialog requested by a script
    private val luaSettings = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
    val scriptEnv = MutableStateFlow("Lua env: not connected")   // state of the Lua environment's own connection

    // UI form state lives here so it can be saved/loaded as a workspace
    var luaConn by mutableStateOf(LuaConnForm())                // graphical settings of the Lua environment (Script tab)
    val luaEnv = LuaEnv(this) { scriptEnv.value = it }
    var conn by mutableStateOf(ConnForm())
    var writeForm by mutableStateOf(WriteForm())
    var writeOpen by mutableStateOf(false)
    val writeNote = MutableStateFlow("")
    var scriptCode by mutableStateOf(SAMPLE_SCRIPT)
    var scriptName by mutableStateOf("script.lua")
    var loadGen by mutableIntStateOf(0)   // bumped after a workspace load so screens re-read the forms

    private var port: UsbSerialPort? = null
    private var master: ModbusMaster? = null
    // several independent polls share the one master (requests are queued on the bus)
    val pollItems = mutableStateListOf<PollItem>()
    var selectedPoll by mutableIntStateOf(0)
    val pollStates = mutableStateMapOf<Int, PollState>()
    val pollDefs = mutableStateMapOf<Int, PollDef>()
    val pollRunning = mutableStateMapOf<Int, Boolean>()
    private val engines = HashMap<Int, PollEngine>()
    private val engineJobs = HashMap<Int, Job>()
    private var nextPollId = 1
    private var lua: LuaScript? = null
    private var driver: UsbSerialDriver? = null
    private val owners = java.util.concurrent.ConcurrentHashMap<String, String>()                       // adapter name -> owner
    private val permWait = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private fun ts() = synchronized(fmt) { fmt.format(Date()) }

    private fun deviceFrom(i: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else @Suppress("DEPRECATION") i.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                ACTION_PERM -> deviceFrom(i)?.deviceName?.let { permWait[it]?.complete(i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (connected.value && deviceFrom(i)?.deviceName == driver?.device?.deviceName) { disconnect(); status.value = "USB device detached" }
                    if (deviceFrom(i)?.deviceName == luaEnv.adapterName) luaEnv.close()
                    refresh()
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> refresh()
            }
        }
    }

    init {
        val f = IntentFilter(ACTION_PERM).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED); addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        }
        ContextCompat.registerReceiver(app, rx, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
        addPoll()
        try { File(app.filesDir, "last_workspace.json").takeIf { it.exists() }?.let { loadWorkspace(it.readText()) } } catch (_: Exception) {}
        try { File(app.filesDir, "last_lua_workspace.json").takeIf { it.exists() }?.let { loadLuaWorkspace(it.readText()) } } catch (_: Exception) {}
    }

    override fun onCleared() { disconnect(); luaEnv.close(); app.unregisterReceiver(rx) }

    // ---------------- USB ----------------
    fun refresh() { devices.value = listAdapters() }

    // ---- USB bus shared by the workspace (Connect/Poll tabs) and the Lua environment; one adapter has one owner ----
    override fun listAdapters(): List<UsbSerialDriver> = UsbSerialProber.getDefaultProber().findAllDrivers(usb)

    override suspend fun open(d: UsbSerialDriver, owner: String): UsbSerialPort {
        val name = d.device.deviceName
        val prev = owners.putIfAbsent(name, owner)
        if (prev != null) throw IOException("adapter is already in use by $prev")
        try {
            if (!usb.hasPermission(d.device)) {
                val w = CompletableDeferred<Boolean>(); permWait[name] = w
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pi = PendingIntent.getBroadcast(app, 0, Intent(ACTION_PERM).setPackage(app.packageName), flags)
                usb.requestPermission(d.device, pi)
                val ok = withTimeoutOrNull(60_000L) { w.await() } ?: false
                permWait.remove(name)
                if (!ok) throw IOException("USB permission denied")
            }
            val conn = usb.openDevice(d.device) ?: throw IOException("openDevice failed")
            val p = d.ports[0]; p.open(conn)
            return p
        } catch (e: Exception) { owners.remove(name); throw e }
    }

    override fun release(d: UsbSerialDriver) { owners.remove(d.device.deviceName) }

    fun connect(d: UsbSerialDriver, s: Settings) {
        status.value = "Connecting..."
        viewModelScope.launch {
            try {
                val p = open(d, "the Connect/Poll tabs")
                try {
                    port = p; driver = d
                    master = ModbusMaster(p, onTraffic = { tx, b -> onTraffic(tx, b) })
                    applySettings(s)
                    connected.value = true
                    status.value = "Connected: ${d.device.deviceName}"
                } catch (e: Exception) {
                    try { p.close() } catch (_: Exception) {}
                    release(d); port = null; master = null; driver = null; throw e
                }
            } catch (e: Exception) { status.value = "Error: ${e.message}" }
        }
    }

    fun applySettings(s: Settings) {
        val m = master ?: return
        try {
            m.apply(s.cfg); m.timeoutMs = s.timeout; m.retries = s.retries; m.interFrameMs = s.delay; m.rtsDirection = s.rts
            note.value = "Settings applied"
        } catch (e: Exception) { note.value = "Settings error: ${e.message}" }
    }

    fun disconnect() {
        stopAllPolls(); stopScript()
        try { port?.close() } catch (_: Exception) {}
        driver?.let { release(it) }
        driver = null; port = null; master = null; connected.value = false; status.value = "Disconnected"
    }

    // ---------------- Polls (any number, each with its own slave ID / FC / address range) ----------------
    fun addPoll(copyFrom: PollItem? = null) {
        val id = nextPollId++
        pollItems.add(PollItem(id, "Poll $id", copyFrom?.form ?: PollForm()))
        selectedPoll = pollItems.lastIndex
    }

    fun removePoll(id: Int) {
        stopPoll(id)
        pollItems.removeAll { it.id == id }
        pollStates.remove(id); pollDefs.remove(id); pollRunning.remove(id)
        selectedPoll = selectedPoll.coerceIn(0, (pollItems.size - 1).coerceAtLeast(0))
    }

    fun updatePoll(id: Int, change: (PollItem) -> PollItem) {
        val i = pollItems.indexOfFirst { it.id == id }
        if (i >= 0) pollItems[i] = change(pollItems[i])
    }

    fun startPoll(id: Int) {
        val m = master ?: run { note.value = "Not connected - use the Connect tab first"; return }
        val item = pollItems.firstOrNull { it.id == id } ?: return
        stopPoll(id)
        val def = try { item.form.toDef() } catch (e: Exception) { note.value = "Invalid poll settings: ${e.message}"; return }
        val e = PollEngine(m, viewModelScope); engines[id] = e
        pollStates[id] = PollState(); pollDefs[id] = def; pollRunning[id] = true
        engineJobs[id] = viewModelScope.launch { e.state.collect { pollStates[id] = it } }
        e.start(def)
    }

    /** "OK" in the Setup dialog: store the definition and restart the poll if it is running. */
    fun applySetup(id: Int, name: String, form: PollForm) {
        updatePoll(id) { p -> p.copy(name = name.ifBlank { p.name }, form = form) }
        if (pollRunning[id] == true) startPoll(id)
    }

    fun resetPoll(id: Int) { val e = engines[id]; if (e != null) e.resetCounters() else pollStates[id] = PollState() }

    fun openWrite(prefill: WriteForm?) {
        if (prefill != null) writeForm = prefill
        writeNote.value = ""
        writeOpen = true
    }

    fun stopPoll(id: Int) { engines.remove(id)?.stop(); engineJobs.remove(id)?.cancel(); pollRunning[id] = false }
    fun startAllPolls() { pollItems.toList().forEach { startPoll(it.id) } }
    fun stopAllPolls() { engines.keys.toList().forEach { stopPoll(it) } }

    /** Write one cell of a poll table (FC05 for coils, FC06/FC16 for holding registers using the poll's type/order). */
    fun writeCell(def: PollDef, index: Int, text: String) {
        val m = master ?: return
        viewModelScope.launch {
            try {
                if (def.fc == 1) {
                    m.writeCoil(def.unit, def.addr + index, bit(text.trim()))
                } else {
                    val regs = Codec.encode(listOf<Any>(text.trim()), def.type, def.order)
                    val a = def.addr + index * def.type.regs
                    if (regs.size == 1) m.writeReg(def.unit, a, regs[0]) else m.writeRegs(def.unit, a, regs)
                }
                note.value = "Written OK"
            } catch (e: Exception) { note.value = "Write failed: ${e.message}" }
        }
    }

    private fun bit(s: String) = s == "1" || s.equals("true", true) || s.equals("on", true)

    /** Write dialog: FC05 / FC06 / FC15 / FC16 to any slave ID and address (slave 0 = broadcast). A single register can use FC16. */
    fun writeNow(f: WriteForm) {
        val m = master ?: run { writeNote.value = "✗ not connected - use the Connect tab first"; return }
        viewModelScope.launch {
            writeNote.value = "Writing…"
            try {
                val unit = f.unit.trim().toInt()
                require(unit in 0..247) { "slave ID must be 0..247" }
                val fc = f.fc.take(2).toInt()
                val addr = f.addr.trim().toInt() - (if (f.base1) 1 else 0)
                require(addr in 0..65535) { "address out of range" }
                val tmo = f.timeout.trim().toIntOrNull()?.coerceAtLeast(50)
                val t = DType.parse(f.type); val o = Order.parse(f.order)
                val toks = if (t == DType.STR && (fc == 6 || fc == 16)) listOf(f.values) else f.values.split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }
                require(toks.isNotEmpty()) { "enter a value" }
                val msg = when (fc) {
                    5 -> {
                        require(toks.size == 1) { "FC05 writes one coil - use FC15 for several" }
                        m.writeCoil(unit, addr, bit(toks[0]), tmo); "FC05 coil $addr"
                    }
                    15 -> { m.writeCoils(unit, addr, toks.map { bit(it) }, tmo); "FC15 ${toks.size} coils from $addr" }
                    6 -> {
                        require(toks.size == 1) { "FC06 writes one register - use FC16 for several" }
                        val r = Codec.encode(listOf<Any>(toks[0]), t, o)
                        require(r.size == 1) { "this type needs ${r.size} registers - use FC16" }
                        m.writeReg(unit, addr, r[0], tmo); "FC06 register $addr"
                    }
                    16 -> { val r = Codec.encode(toks, t, o); m.writeRegs(unit, addr, r, tmo); "FC16 ${r.size} register(s) from $addr" }
                    else -> throw IllegalArgumentException("function must be 05, 06, 15 or 16")
                }
                writeNote.value = "✓ Response ok - $msg (slave $unit)"
                if (f.closeOnOk) writeOpen = false
            } catch (e: ModbusException) { writeNote.value = "✗ ${e.message}" }
            catch (e: Exception) { writeNote.value = "✗ ${e.message}" }
        }
    }

    // ---------------- Script ----------------
    private suspend fun askUser(p: String, d: String): String? {
        val r = CompletableDeferred<String?>(); ask.value = AskReq(p, d, r); return r.await()
    }
    fun answer(v: String?) { ask.value?.result?.complete(v); ask.value = null }

    private fun logScript(s: String) { scriptLog.update { (it + "${ts()}  $s").takeLast(500) } }
    fun clearScriptLog() { scriptLog.value = emptyList() }

    fun runScript(code: String) {
        if (scriptRunning.value) return
        val l = LuaScript(luaEnv, { logScript(it) }, { p, d -> askUser(p, d) }, { t, m, f -> askFormUser(t, m, f) }, this, scriptName, { luaConn }); lua = l
        scriptRunning.value = true
        viewModelScope.launch {
            try { l.run(code) } finally { scriptRunning.value = false; luaEnv.status() }
        }
    }

    fun stopScript() { lua?.stop(); answer(null); answerForm(null) }

    private fun onTraffic(tx: Boolean, b: ByteArray) {
        if (trafficPaused.value) return
        val line = "${ts()} ${if (tx) "TX" else "RX"}  ${b.joinToString(" ") { "%02X".format(it) }}"
        traffic.update { (it + line).takeLast(400) }
    }
    fun clearTraffic() { traffic.value = emptyList() }

    // ---------------- workspace (connection + poll page + current script + all saved scripts) ----------------
    fun workspaceJson(): String {
        val o = JSONObject().put("format", "modbuspoll-workspace").put("version", 1)
        val c = conn
        o.put("connection", JSONObject().put("baud", c.baud).put("data", c.data).put("parity", c.parity).put("stop", c.stop)
            .put("timeout", c.timeout).put("retries", c.retries).put("delay", c.delay).put("rts", c.rts))
        val arr = org.json.JSONArray()
        pollItems.forEach { it ->
            val p = it.form
            arr.put(JSONObject().put("name", it.name).put("unit", p.unit).put("fc", p.fc).put("addr", p.addr).put("qty", p.qty)
                .put("interval", p.interval).put("base1", p.base1).put("type", p.type).put("order", p.order)
                .put("timeout", p.timeout).put("retries", p.retries))
        }
        o.put("polls", arr)
        val w = writeForm
        o.put("write", JSONObject().put("unit", w.unit).put("fc", w.fc).put("addr", w.addr).put("values", w.values)
            .put("type", w.type).put("order", w.order).put("base1", w.base1)
            .put("timeout", w.timeout).put("closeOnOk", w.closeOnOk))
        return o.toString(2)
    }

    fun loadWorkspace(text: String) {
        val o = JSONObject(text)
        require(o.optString("format") == "modbuspoll-workspace") { "not a Modbus Poll workspace file" }
        o.optJSONObject("connection")?.let { c ->
            val d = conn
            conn = ConnForm(c.optString("baud", d.baud), c.optString("data", d.data), c.optString("parity", d.parity),
                c.optString("stop", d.stop), c.optString("timeout", d.timeout), c.optString("retries", d.retries),
                c.optString("delay", d.delay), c.optBoolean("rts", d.rts))
        }
        stopAllPolls()
        fun pf(p: JSONObject, d: PollForm) = PollForm(p.optString("unit", d.unit), p.optString("fc", d.fc), p.optString("addr", d.addr),
            p.optString("qty", d.qty), p.optString("interval", d.interval), p.optBoolean("base1", d.base1),
            p.optString("type", d.type), p.optString("order", d.order),
            p.optString("timeout", d.timeout), p.optString("retries", d.retries))
        val loaded = mutableListOf<PollItem>()
        val arr = o.optJSONArray("polls")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                loaded.add(PollItem(nextPollId++, p.optString("name", "Poll ${i + 1}"), pf(p, PollForm())))
            }
        } else {
            o.optJSONObject("poll")?.let { p -> loaded.add(PollItem(nextPollId++, "Poll 1", pf(p, PollForm()))) }   // older single-poll files
        }
        if (loaded.isNotEmpty()) {
            pollItems.clear(); pollItems.addAll(loaded); selectedPoll = 0
            pollStates.clear(); pollDefs.clear(); pollRunning.clear()
        }
        o.optJSONObject("write")?.let { w ->
            val d = writeForm
            writeForm = WriteForm(w.optString("unit", d.unit), w.optString("fc", d.fc), w.optString("addr", d.addr),
                w.optString("values", d.values), w.optString("type", d.type), w.optString("order", d.order), w.optBoolean("base1", d.base1),
                w.optString("timeout", d.timeout), w.optBoolean("closeOnOk", d.closeOnOk))
        }
        loadGen++
    }

    fun saveWorkspaceTo(uri: Uri) {
        try {
            app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(workspaceJson().toByteArray()) }
            note.value = "Workspace saved"
        } catch (e: Exception) { note.value = "Save failed: ${e.message}" }
    }

    fun loadWorkspaceFrom(uri: Uri) {
        try {
            val t = app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: error("cannot read file")
            loadWorkspace(t); note.value = "Workspace loaded (press Connect, then Start)"
        } catch (e: Exception) { note.value = "Load failed: ${e.message}" }
    }

    /** Called from MainActivity.onStop so the app reopens exactly as you left it. */
    fun autosave() {
        try { File(app.filesDir, "last_workspace.json").writeText(workspaceJson()) } catch (_: Exception) {}
        try { File(app.filesDir, "last_lua_workspace.json").writeText(luaWorkspaceJson()) } catch (_: Exception) {}
    }

    // ---------------- Lua workspace: scripts + remembered script settings (its own file, separate from the Connect/Poll workspace) ----------------
    override fun loadSettings(key: String): Map<String, String> = luaSettings[key] ?: emptyMap()
    override fun saveSettings(key: String, values: Map<String, String>) { luaSettings[key] = values.toMap() }
    fun clearSettings() { luaSettings.clear(); scriptNote.value = "Remembered script settings cleared" }

    fun luaWorkspaceJson(): String {
        val o = JSONObject().put("format", "modbuspoll-lua-workspace").put("version", 1)
        o.put("script", JSONObject().put("name", scriptName).put("code", scriptCode))
        val lc = luaConn
        o.put("connection", JSONObject().put("adapter", lc.adapter).put("baud", lc.baud).put("format", lc.format).put("id", lc.id)
            .put("timeout", lc.timeout).put("retries", lc.retries).put("delay", lc.delay).put("rts", lc.rts))
        val all = JSONObject(); listScripts().forEach { all.put(it, loadScript(it)) }
        o.put("scripts", all)
        val st = JSONObject(); luaSettings.forEach { (k, v) -> st.put(k, JSONObject(v)) }
        o.put("settings", st)
        return o.toString(2)
    }

    fun loadLuaWorkspace(text: String) {
        val o = JSONObject(text)
        require(o.optString("format") == "modbuspoll-lua-workspace") { "not a Lua workspace file" }
        o.optJSONObject("script")?.let { s -> scriptName = s.optString("name", scriptName); scriptCode = s.optString("code", scriptCode) }
        o.optJSONObject("connection")?.let { c ->
            val d = luaConn
            luaConn = LuaConnForm(c.optString("adapter", d.adapter), c.optString("baud", d.baud), c.optString("format", d.format),
                c.optString("id", d.id), c.optString("timeout", d.timeout), c.optString("retries", d.retries),
                c.optString("delay", d.delay), c.optBoolean("rts", d.rts))
        }
        o.optJSONObject("scripts")?.let { s -> s.keys().forEach { k -> File(dir, clean(k)).writeText(s.getString(k)) } }
        o.optJSONObject("settings")?.let { st ->
            luaSettings.clear()
            st.keys().forEach { k -> val m = st.getJSONObject(k); luaSettings[k] = m.keys().asSequence().associateWith { x -> m.getString(x) } }
        }
        loadGen++
    }

    fun saveLuaWorkspaceTo(uri: Uri) {
        try {
            app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(luaWorkspaceJson().toByteArray()) }
            scriptNote.value = "Lua workspace saved"
        } catch (e: Exception) { scriptNote.value = "Save failed: ${e.message}" }
    }

    fun loadLuaWorkspaceFrom(uri: Uri) {
        try {
            val t = app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: error("cannot read file")
            loadLuaWorkspace(t); scriptNote.value = "Lua workspace loaded"
        } catch (e: Exception) { scriptNote.value = "Load failed: ${e.message}" }
    }

    // ---- Script tab "Connection" panel: connect the Lua environment graphically ----
    fun luaConnect() {
        if (luaEnv.connected) { scriptNote.value = "Lua environment is already connected"; return }
        viewModelScope.launch {
            try {
                luaEnv.loadFrom(luaConn)
                val list = luaEnv.listAdapters()
                if (list.isEmpty()) throw IOException("no USB-serial adapter found")
                luaEnv.connect(luaEnv.pickAdapter(list)); luaEnv.byScript = false
                scriptNote.value = "Lua environment connected"
            } catch (e: Exception) { scriptNote.value = "Connect failed: ${e.message}" }
        }
    }
    fun luaDisconnect() { luaEnv.close(); scriptNote.value = "Lua environment disconnected" }
    fun luaApply() {
        try { luaEnv.loadFrom(luaConn); luaEnv.applyAll(); luaEnv.status(); scriptNote.value = "Connection settings applied" }
        catch (e: Exception) { scriptNote.value = "Apply failed: ${e.message}" }
    }

    /** Used by the Help tab: append an example to the script editor. */
    fun insertSnippet(code: String) {
        scriptCode = if (scriptCode.isBlank()) code else scriptCode.trimEnd() + "\n\n" + code + "\n"
        loadGen++
    }

    private suspend fun askFormUser(title: String, message: String, fields: List<FormField>): Map<String, String>? {
        val r = CompletableDeferred<Map<String, String>?>(); form.value = FormReq(title, message, fields, r); return r.await()
    }
    fun answerForm(v: Map<String, String>?) { form.value?.result?.complete(v); form.value = null }

    // ---------------- script files ----------------
    private val dir get() = File(app.filesDir, "scripts").apply { mkdirs() }
    private fun clean(n: String) = n.trim().replace(Regex("[^A-Za-z0-9_.-]"), "_").let { if (it.endsWith(".lua")) it else "$it.lua" }
    fun listScripts(): List<String> = dir.list()?.filter { it.endsWith(".lua") }?.sorted() ?: emptyList()
    fun loadScript(n: String): String = File(dir, n).readText()
    fun saveScript(n: String, code: String): String { val f = clean(n); File(dir, f).writeText(code); return f }
    fun deleteScript(n: String) { File(dir, n).delete() }
    fun listExamples(): List<String> = app.assets.list("examples")?.toList() ?: emptyList()
    fun loadExample(n: String): String = app.assets.open("examples/$n").bufferedReader().use { it.readText() }
}

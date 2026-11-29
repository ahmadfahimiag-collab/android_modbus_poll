package com.example.modbuspoll

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.hoho.android.usbserial.driver.UsbSerialPort

private val Mono = FontFamily.Monospace

@Composable fun App(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("🔌" to "Connect", "📊" to "Poll", "📜" to "Script", "📡" to "Traffic", "📖" to "Help")
    Scaffold(bottomBar = {
        NavigationBar { tabs.forEachIndexed { i, t ->
            NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Text(t.first) }, label = { Text(t.second) })
        } }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) { 0 -> ConnectScreen(vm); 1 -> PollScreen(vm); 2 -> ScriptScreen(vm); 3 -> TrafficScreen(vm); else -> HelpScreen(vm) { tab = 2 } }
        }
    }
    AskDialog(vm)
    FormDialog(vm)
}

@Composable fun Choice(label: String, options: List<String>, value: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("$label: $value", maxLines = 1) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onPick(o); open = false }) }
        }
    }
}

@Composable fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, number: Boolean = true) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text))
}

// ============================ Connect ============================
@Composable fun ConnectScreen(vm: MainViewModel) {
    val devices by vm.devices.collectAsState(); val status by vm.status.collectAsState()
    val connected by vm.connected.collectAsState(); val note by vm.note.collectAsState()
    val saveWs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) vm.saveWorkspaceTo(u) }
    val loadWs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.loadWorkspaceFrom(u) }
    var sel by rememberSaveable { mutableIntStateOf(0) }
    var baud by rememberSaveable(vm.loadGen) { mutableStateOf(vm.conn.baud) }
    var data by rememberSaveable(vm.loadGen) { mutableStateOf(vm.conn.data) }
    var parity by rememberSaveable(vm.loadGen) { mutableStateOf(vm.conn.parity) }
    var stop by rememberSaveable(vm.loadGen) { mutableStateOf(vm.conn.stop) }
    var timeout by rememberSaveable(vm.loadGen) { mutableStateOf(vm.conn.timeout) }
    var retries by rememberSaveable(vm.loadGen) { mutableStateOf(vm.conn.retries) }
    var delay by rememberSaveable(vm.loadGen) { mutableStateOf(vm.conn.delay) }
    var rts by rememberSaveable(vm.loadGen) { mutableStateOf(vm.conn.rts) }
    SideEffect { vm.conn = ConnForm(baud, data, parity, stop, timeout, retries, delay, rts) }
    val parityMap = mapOf("N" to UsbSerialPort.PARITY_NONE, "E" to UsbSerialPort.PARITY_EVEN, "O" to UsbSerialPort.PARITY_ODD)

    fun settings() = Settings(
        SerialCfg(baud.toIntOrNull() ?: 9600, data.toIntOrNull() ?: 8, parityMap[parity]!!,
            if (stop == "2") UsbSerialPort.STOPBITS_2 else UsbSerialPort.STOPBITS_1),
        timeout.toIntOrNull() ?: 1000, retries.toIntOrNull() ?: 0, delay.toLongOrNull() ?: 5L, rts)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(status, style = MaterialTheme.typography.titleMedium)
        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { vm.refresh() }) { Text("Scan USB devices") }
        if (devices.isEmpty()) Text("No USB-serial adapter found. Plug it in via OTG cable.")
        devices.forEachIndexed { i, d ->
            Row(Modifier.fillMaxWidth().clickable { sel = i }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = sel == i, onClick = { sel = i })
                Text("${d.javaClass.simpleName.removeSuffix("SerialDriver")}  VID ${"%04X".format(d.device.vendorId)}  PID ${"%04X".format(d.device.productId)}")
            }
        }
        HorizontalDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Baud", baud, { baud = it }, Modifier.weight(1f))
            Choice("Data", listOf("7", "8"), data, { data = it }, Modifier.weight(1f).align(Alignment.CenterVertically))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Parity", listOf("N", "E", "O"), parity, { parity = it }, Modifier.weight(1f))
            Choice("Stop", listOf("1", "2"), stop, { stop = it }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Timeout ms", timeout, { timeout = it }, Modifier.weight(1f))
            Field("Retries", retries, { retries = it }, Modifier.weight(1f))
        }
        Field("Delay between frames ms", delay, { delay = it }, Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = rts, onCheckedChange = { rts = it }); Spacer(Modifier.width(8.dp))
            Text("RTS direction control (only if adapter lacks auto-direction)")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!connected) Button(enabled = devices.isNotEmpty(), onClick = { devices.getOrNull(sel)?.let { vm.connect(it, settings()) } }) { Text("Connect") }
            else Button(onClick = { vm.disconnect() }) { Text("Disconnect") }
            OutlinedButton(enabled = connected, onClick = { vm.applySettings(settings()) }) { Text("Apply settings") }
        }
        HorizontalDivider()
        Text("Workspace (connection settings + poll page; scripts have their own Lua workspace)", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { saveWs.launch("workspace.mbws.json") }) { Text("Save workspace…") }
            OutlinedButton(onClick = { loadWs.launch(arrayOf("*/*")) }) { Text("Load workspace…") }
        }
    }
}

// ============================ Poll ============================
@Composable fun PollScreen(vm: MainViewModel) {
    val connected by vm.connected.collectAsState(); val polling by vm.polling.collectAsState()
    val st by vm.pollState.collectAsState(); val def by vm.pollDef.collectAsState(); val note by vm.note.collectAsState()
    var unit by rememberSaveable(vm.loadGen) { mutableStateOf(vm.pollForm.unit) }
    var fc by rememberSaveable(vm.loadGen) { mutableStateOf(vm.pollForm.fc) }
    var addr by rememberSaveable(vm.loadGen) { mutableStateOf(vm.pollForm.addr) }
    var qty by rememberSaveable(vm.loadGen) { mutableStateOf(vm.pollForm.qty) }
    var interval by rememberSaveable(vm.loadGen) { mutableStateOf(vm.pollForm.interval) }
    var base1 by rememberSaveable(vm.loadGen) { mutableStateOf(vm.pollForm.base1) }
    var type by rememberSaveable(vm.loadGen) { mutableStateOf(vm.pollForm.type) }
    var order by rememberSaveable(vm.loadGen) { mutableStateOf(vm.pollForm.order) }
    SideEffect { vm.pollForm = PollForm(unit, fc, addr, qty, interval, base1, type, order) }
    var edit by remember { mutableStateOf<Int?>(null) }
    var editText by remember { mutableStateOf("") }
    val fcs = listOf("1 - Coils", "2 - Discrete inputs", "3 - Holding regs", "4 - Input regs")
    val off = if (base1) 1 else 0

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Slave ID", unit, { unit = it }, Modifier.weight(1f))
            Choice("FC", fcs, fc, { fc = it }, Modifier.weight(2f).align(Alignment.CenterVertically))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Address", addr, { addr = it }, Modifier.weight(1f))
            Field("Quantity (regs)", qty, { qty = it }, Modifier.weight(1f))
            Field("Scan ms", interval, { interval = it }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Choice("Type", DType.values().map { it.name }, type, { type = it }, Modifier.weight(1f))
            Choice("Order", Order.values().map { it.name }, order, { order = it }, Modifier.weight(1f))
            Switch(checked = base1, onCheckedChange = { base1 = it }); Text("base 1", fontSize = 12.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = connected, onClick = {
                if (polling) vm.stopPoll() else vm.startPoll(PollDef(
                    unit.toIntOrNull() ?: 1, fc.first().digitToInt(),
                    ((addr.toIntOrNull() ?: 0) - off).coerceAtLeast(0), qty.toIntOrNull() ?: 10,
                    (interval.toLongOrNull() ?: 1000L).coerceAtLeast(20L), DType.valueOf(type), Order.valueOf(order)))
            }) { Text(if (polling) "Stop" else "Start") }
            Text("OK ${st.ok}  Err ${st.err}  ${st.lastMs} ms", fontFamily = Mono, fontSize = 12.sp)
        }
        if (st.lastError != null) Text("⚠ ${st.lastError}", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        if (note.isNotEmpty()) Text(note, fontSize = 12.sp)
        HorizontalDivider()

        val d = def
        val cells: List<String> = when {
            d == null -> emptyList()
            d.fc <= 2 -> st.values.map { it.toString() }
            else -> Codec.format(st.values, d.type, d.order)
        }
        val step = if (d == null || d.fc <= 2) 1 else d.type.regs
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(cells) { i, v ->
                Row(Modifier.fillMaxWidth()
                    .clickable(enabled = d != null && (d.fc == 1 || d.fc == 3)) { edit = i; editText = v }
                    .padding(vertical = 6.dp, horizontal = 4.dp)) {
                    Text("${(d?.addr ?: 0) + i * step + off}", fontFamily = Mono, modifier = Modifier.width(80.dp))
                    Text(v, fontFamily = Mono)
                }
                HorizontalDivider()
            }
        }
    }
    val e = edit; val dd = def
    if (e != null && dd != null) AlertDialog(
        onDismissRequest = { edit = null },
        title = { Text("Write address ${dd.addr + e * (if (dd.fc <= 2) 1 else dd.type.regs) + off}") },
        text = { Field("Value (${if (dd.fc == 1) "0/1" else dd.type.name})", editText, { editText = it }, number = false) },
        confirmButton = { TextButton(onClick = { vm.writeCell(dd, e, editText); edit = null }) { Text("Write") } },
        dismissButton = { TextButton(onClick = { edit = null }) { Text("Cancel") } })
}

// ============================ Script ============================
@Composable fun ScriptScreen(vm: MainViewModel) {
    val log by vm.scriptLog.collectAsState(); val running by vm.scriptRunning.collectAsState()
    val sNote by vm.scriptNote.collectAsState()
    val saveLua = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) vm.saveLuaWorkspaceTo(u) }
    val loadLua = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.loadLuaWorkspaceFrom(u) }
    var code by rememberSaveable(vm.loadGen) { mutableStateOf(vm.scriptCode) }
    var name by rememberSaveable(vm.loadGen) { mutableStateOf(vm.scriptName) }
    SideEffect { vm.scriptCode = code; vm.scriptName = name }
    var openMenu by remember { mutableStateOf(false) }
    var exMenu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(log.size) { if (log.isNotEmpty()) listState.animateScrollToItem(log.size - 1) }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LuaConnPanel(vm)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { saveLua.launch("scripts.mblua.json") }) { Text("Save Lua workspace…", fontSize = 12.sp) }
            TextButton(onClick = { loadLua.launch(arrayOf("*/*")) }) { Text("Load…", fontSize = 12.sp) }
            TextButton(onClick = { vm.clearSettings() }) { Text("Reset settings", fontSize = 12.sp) }
        }
        if (sNote.isNotEmpty()) Text(sNote, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!running) Button(onClick = { vm.runScript(code) }) { Text("▶ Run") }
            else Button(onClick = { vm.stopScript() }) { Text("■ Stop") }
            OutlinedButton(onClick = { name = vm.saveScript(name, code) }) { Text("Save") }
            Box {
                OutlinedButton(onClick = { openMenu = true }) { Text("Open") }
                DropdownMenu(expanded = openMenu, onDismissRequest = { openMenu = false }) {
                    val l = vm.listScripts()
                    if (l.isEmpty()) DropdownMenuItem(text = { Text("(none saved)") }, onClick = { openMenu = false })
                    l.forEach { n -> DropdownMenuItem(text = { Text(n) }, onClick = { code = vm.loadScript(n); name = n; openMenu = false }) }
                }
            }
            Box {
                OutlinedButton(onClick = { exMenu = true }) { Text("Examples") }
                DropdownMenu(expanded = exMenu, onDismissRequest = { exMenu = false }) {
                    vm.listExamples().forEach { n -> DropdownMenuItem(text = { Text(n) }, onClick = { code = vm.loadExample(n); name = n; exMenu = false }) }
                }
            }
        }
        OutlinedTextField(name, { name = it }, label = { Text("File name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(code, { code = it }, modifier = Modifier.fillMaxWidth().weight(1.3f),
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = Mono, fontSize = 13.sp), label = { Text("Lua") })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Console", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.clearScriptLog() }) { Text("Clear") }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState) {
            itemsIndexed(log) { _, l -> Text(l, fontFamily = Mono, fontSize = 12.sp) }
        }
    }
}

// ============================ Traffic ============================
@Composable fun TrafficScreen(vm: MainViewModel) {
    val lines by vm.traffic.collectAsState(); val paused by vm.trafficPaused.collectAsState()
    val clip = LocalClipboardManager.current
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty() && !paused) listState.scrollToItem(lines.size - 1) }
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = paused, onCheckedChange = { vm.trafficPaused.value = it }); Text("Pause")
            OutlinedButton(onClick = { vm.clearTraffic() }) { Text("Clear") }
            OutlinedButton(onClick = { clip.setText(AnnotatedString(lines.joinToString("\n"))) }) { Text("Copy") }
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            itemsIndexed(lines) { _, l ->
                Text(l, fontFamily = Mono, fontSize = 11.sp,
                    color = if ("TX" in l.substring(13, 15)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable fun AskDialog(vm: MainViewModel) {
    val req by vm.ask.collectAsState()
    req?.let { r ->
        var text by remember(r) { mutableStateOf(r.default) }
        AlertDialog(onDismissRequest = { vm.answer(null) }, title = { Text(r.prompt) },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.answer(text) }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { vm.answer(null) }) { Text("Cancel") } })
    }
}

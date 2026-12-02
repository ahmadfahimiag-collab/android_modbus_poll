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
    var wsMenu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(log.size) { if (log.isNotEmpty()) listState.animateScrollToItem(log.size - 1) }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LuaConnPanel(vm)
        val pad = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (!running) Button(contentPadding = pad, onClick = { vm.runScript(code) }) { Text("▶ Run", fontSize = 13.sp, maxLines = 1, softWrap = false) }
            else Button(contentPadding = pad, onClick = { vm.stopScript() }) { Text("■ Stop", fontSize = 13.sp, maxLines = 1, softWrap = false) }
            OutlinedButton(contentPadding = pad, onClick = { name = vm.saveScript(name, code) }) { Text("Save", fontSize = 13.sp, maxLines = 1, softWrap = false) }
            Box {
                OutlinedButton(contentPadding = pad, onClick = { openMenu = true }) { Text("Open ▾", fontSize = 13.sp, maxLines = 1, softWrap = false) }
                DropdownMenu(expanded = openMenu, onDismissRequest = { openMenu = false }) {
                    val l = vm.listScripts()
                    if (l.isEmpty()) DropdownMenuItem(text = { Text("(none saved)") }, onClick = { openMenu = false })
                    l.forEach { n -> DropdownMenuItem(text = { Text(n) }, onClick = { code = vm.loadScript(n); name = n; openMenu = false }) }
                }
            }
            Box {
                OutlinedButton(contentPadding = pad, onClick = { exMenu = true }) { Text("Examples ▾", fontSize = 13.sp, maxLines = 1, softWrap = false) }
                DropdownMenu(expanded = exMenu, onDismissRequest = { exMenu = false }) {
                    vm.listExamples().forEach { n -> DropdownMenuItem(text = { Text(n) }, onClick = { code = vm.loadExample(n); name = n; exMenu = false }) }
                }
            }
            Box {
                TextButton(contentPadding = pad, onClick = { wsMenu = true }) { Text("⋮ Workspace", fontSize = 13.sp, maxLines = 1, softWrap = false) }
                DropdownMenu(expanded = wsMenu, onDismissRequest = { wsMenu = false }) {
                    DropdownMenuItem(text = { Text("Save Lua workspace…") }, onClick = { wsMenu = false; saveLua.launch("scripts.mblua.json") })
                    DropdownMenuItem(text = { Text("Load Lua workspace…") }, onClick = { wsMenu = false; loadLua.launch(arrayOf("*/*")) })
                    DropdownMenuItem(text = { Text("Reset remembered settings") }, onClick = { wsMenu = false; vm.clearSettings() })
                }
            }
        }
        if (sNote.isNotEmpty()) Text(sNote, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("File: ", fontSize = 12.sp)
            androidx.compose.foundation.text.BasicTextField(value = name, onValueChange = { name = it }, singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = Mono, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.weight(1f))
        }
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

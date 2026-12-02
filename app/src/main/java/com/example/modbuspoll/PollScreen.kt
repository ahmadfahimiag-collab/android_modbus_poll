package com.example.modbuspoll

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val Mono2 = FontFamily.Monospace
private val POLL_FCS = listOf("1 - Read Coils", "2 - Read Discrete Inputs", "3 - Read Holding Registers", "4 - Read Input Registers")

/**
 * Modbus Poll layout: a toolbar, one header line per poll ("Tx = n: Err = n: ID = n: F = nn: SR = nnnms", own counters),
 * the data table of the selected poll (most of the screen), and dialogs for Setup (Read/Write Definition) and Write.
 */
@Composable fun PollScreen(vm: MainViewModel) {
    val connected by vm.connected.collectAsState()
    val note by vm.note.collectAsState()
    val items = vm.pollItems
    val sel = vm.selectedPoll.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val cur = items.getOrNull(sel)
    var setupOpen by remember { mutableStateOf(false) }
    val running = cur != null && vm.pollRunning[cur.id] == true
    val pad = PaddingValues(horizontal = 10.dp, vertical = 2.dp)

    Column(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = connected && cur != null, contentPadding = pad,
                onClick = { cur?.let { if (running) vm.stopPoll(it.id) else vm.startPoll(it.id) } }) { Tb(if (running) "■ Stop" else "▶ Start") }
            OutlinedButton(enabled = connected, contentPadding = pad, onClick = { vm.startAllPolls() }) { Tb("Start all") }
            OutlinedButton(contentPadding = pad, onClick = { vm.stopAllPolls() }) { Tb("Stop all") }
            OutlinedButton(enabled = cur != null, contentPadding = pad, onClick = { setupOpen = true }) { Tb("Setup…") }
            OutlinedButton(contentPadding = pad, onClick = { vm.openWrite(writePrefill(cur)) }) { Tb("✎ Write…") }
            OutlinedButton(contentPadding = pad, onClick = { vm.addPoll(cur); setupOpen = true }) { Tb("+ New") }
            OutlinedButton(enabled = cur != null, contentPadding = pad, onClick = { cur?.let { vm.resetPoll(it.id) } }) { Tb("Reset counters") }
            OutlinedButton(enabled = cur != null && items.size > 1, contentPadding = pad, onClick = { cur?.let { vm.removePoll(it.id) } }) { Tb("Delete") }
        }
        if (!connected) Text("Not connected - open the Connect tab", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)

        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 150.dp)) {
            itemsIndexed(items) { i, p -> PollHeader(vm, p, i == sel) { vm.selectedPoll = i } }
        }
        HorizontalDivider()
        if (cur != null) PollTable(vm, cur, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
        if (note.isNotEmpty()) Text(note, fontSize = 11.sp)
    }
    if (setupOpen && cur != null) SetupDialog(vm, cur) { setupOpen = false }
    if (vm.writeOpen) WriteDialog(vm, connected)
}

@Composable private fun Tb(text: String) = Text(text, fontSize = 12.sp, maxLines = 1, softWrap = false)

/** Like the title bar of a Modbus Poll window: each poll shows its own counters. */
@Composable private fun PollHeader(vm: MainViewModel, p: PollItem, selected: Boolean, onClick: () -> Unit) {
    val f = p.form
    val run = vm.pollRunning[p.id] == true
    val st = vm.pollStates[p.id] ?: PollState()
    val fcN = f.fc.firstOrNull()?.digitToIntOrNull() ?: 3
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val err = run && st.lastError != null
    Column(Modifier.fillMaxWidth().background(bg).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (run) "▶ " else "■ ") + p.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Text(if (!run) "stopped" else if (err) (st.lastError ?: "") else "OK ${st.lastMs}ms", fontSize = 11.sp, maxLines = 1,
                color = if (err) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("Tx = ${st.ok + st.err}: Err = ${st.err}: ID = ${f.unit}: F = ${"%02d".format(fcN)}: SR = ${f.interval}ms: TO = ${f.timeout}ms",
            fontFamily = Mono2, fontSize = 10.5.sp)
    }
}

private fun rowsFor(d: PollDef) = if (d.fc <= 2) d.qty else if (d.type == DType.STR) 1 else d.qty / d.type.regs

/** The data table: as large as possible. Tap a coil / holding-register row to open the Write dialog for it. */
@Composable private fun PollTable(vm: MainViewModel, cur: PollItem, modifier: Modifier) {
    val f = cur.form
    val st = vm.pollStates[cur.id] ?: PollState()
    val d = vm.pollDefs[cur.id] ?: runCatching { f.toDef() }.getOrNull()
    val off = if (f.base1) 1 else 0
    val cells: List<String> = when {
        d == null -> emptyList()
        st.values.isNotEmpty() -> if (d.fc <= 2) st.values.map { it.toString() } else Codec.format(st.values, d.type, d.order)
        else -> List(rowsFor(d).coerceIn(0, 200)) { "-" }
    }
    val step = if (d == null || d.fc <= 2) 1 else d.type.regs
    val writable = d != null && (d.fc == 1 || d.fc == 3)
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)) {
            Text("Address", fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp))
            Text("Value" + if (writable) "   (tap a row to write)" else "", fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(cells) { i, v ->
                Row(Modifier.fillMaxWidth().clickable(enabled = writable) {
                    if (d != null) vm.openWrite(cellPrefill(d, f, i, step, off, v))
                }.padding(vertical = 3.dp, horizontal = 6.dp)) {
                    Text("${(d?.addr ?: 0) + i * step + off}", fontFamily = Mono2, fontSize = 13.sp, modifier = Modifier.width(72.dp))
                    Text(v, fontFamily = Mono2, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (writable) Text("✎", fontSize = 11.sp)
                }
                HorizontalDivider(thickness = 0.5.dp)
            }
        }
    }
}

private fun fcFor(isCoil: Boolean, regs: Int) = when { isCoil -> WRITE_FCS[0]; regs > 1 -> WRITE_FCS[3]; else -> WRITE_FCS[1] }

private fun writePrefill(c: PollItem?): WriteForm? {
    if (c == null) return null
    val f = c.form
    val t = runCatching { DType.valueOf(f.type) }.getOrDefault(DType.U16)
    val coil = (f.fc.firstOrNull()?.digitToIntOrNull() ?: 3) <= 2
    return WriteForm(f.unit, fcFor(coil, t.regs), f.addr, "", f.type, f.order, f.base1, f.timeout)
}

private fun cellPrefill(d: PollDef, f: PollForm, index: Int, step: Int, off: Int, value: String): WriteForm {
    val t = runCatching { DType.valueOf(f.type) }.getOrDefault(DType.U16)
    return WriteForm(d.unit.toString(), fcFor(d.fc == 1, t.regs), ((d.addr) + index * step + off).toString(),
        if (value == "-") "" else value, f.type, f.order, f.base1, f.timeout)
}

// ---------------- dialogs ----------------
@Composable private fun FullDialog(title: String, onClose: () -> Unit, actions: @Composable RowScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.large, tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth(0.96f).heightIn(max = 600.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { actions() }
            }
        }
    }
}

/** Modbus Poll "Read/Write Definition": everything about one poll, including its own timeout and retries. */
@Composable private fun SetupDialog(vm: MainViewModel, cur: PollItem, onClose: () -> Unit) {
    var name by remember(cur.id) { mutableStateOf(cur.name) }
    var f by remember(cur.id) { mutableStateOf(cur.form) }
    FullDialog("Read/Write Definition", onClose, actions = {
        TextButton(onClick = onClose) { Text("Cancel") }
        Button(onClick = { vm.applySetup(cur.id, name, f); onClose() }) { Text("OK") }
    }) {
        Field("Name", name, { name = it }, Modifier.fillMaxWidth(), number = false)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Slave ID", f.unit, { f = f.copy(unit = it) }, Modifier.weight(1f))
            Choice("Function", POLL_FCS, f.fc, { f = f.copy(fc = it) }, Modifier.weight(2f).align(Alignment.CenterVertically))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Address", f.addr, { f = f.copy(addr = it) }, Modifier.weight(1f))
            Field("Quantity", f.qty, { f = f.copy(qty = it) }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Scan rate ms", f.interval, { f = f.copy(interval = it) }, Modifier.weight(1f))
            Field("Timeout ms", f.timeout, { f = f.copy(timeout = it) }, Modifier.weight(1f))
            Field("Retries", f.retries, { f = f.copy(retries = it) }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Display", DType.values().map { it.name }, f.type, { f = f.copy(type = it) }, Modifier.weight(1f))
            Choice("Order", Order.values().map { it.name }, f.order, { f = f.copy(order = it) }, Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = f.base1, onCheckedChange = { f = f.copy(base1 = it) }); Spacer(Modifier.width(8.dp))
            Text("PLC addresses (base 1)", fontSize = 13.sp)
        }
        if (vm.pollRunning[cur.id] == true) Text("The poll is restarted when you press OK.", fontSize = 11.sp)
    }
}

@Composable private fun RowScope.FcRadio(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.weight(1f).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 12.sp)
    }
}

/**
 * Modbus Poll "Write" dialog: slave ID, address, value, function 05/06/15/16 (a single register can be written with
 * FC16 too), result line ("Response ok" / error) that stays visible, optional "close dialog on Response ok".
 */
@Composable private fun WriteDialog(vm: MainViewModel, connected: Boolean) {
    val w = vm.writeForm
    val res by vm.writeNote.collectAsState()
    val isReg = w.fc.startsWith("06") || w.fc.startsWith("16")
    FullDialog("Write", { vm.writeOpen = false }, actions = {
        TextButton(onClick = { vm.writeOpen = false }) { Text("Close") }
        Button(enabled = connected, onClick = { vm.writeNow(w) }) { Text("Send") }
    }) {
        Text("Function", fontSize = 11.sp)
        Row { FcRadio("05 Write single coil", w.fc.startsWith("05")) { vm.writeForm = w.copy(fc = WRITE_FCS[0]) }
              FcRadio("15 Write multiple coils", w.fc.startsWith("15")) { vm.writeForm = w.copy(fc = WRITE_FCS[2]) } }
        Row { FcRadio("06 Write single register", w.fc.startsWith("06")) { vm.writeForm = w.copy(fc = WRITE_FCS[1]) }
              FcRadio("16 Write multiple registers", w.fc.startsWith("16")) { vm.writeForm = w.copy(fc = WRITE_FCS[3]) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Slave ID", w.unit, { vm.writeForm = w.copy(unit = it) }, Modifier.weight(1f))
            Field("Address", w.addr, { vm.writeForm = w.copy(addr = it) }, Modifier.weight(1f))
            Field("Timeout ms", w.timeout, { vm.writeForm = w.copy(timeout = it) }, Modifier.weight(1f))
        }
        if (isReg) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Type", DType.values().map { it.name }, w.type, { vm.writeForm = w.copy(type = it) }, Modifier.weight(1f))
            Choice("Order", Order.values().map { it.name }, w.order, { vm.writeForm = w.copy(order = it) }, Modifier.weight(1f))
        }
        Field(if (isReg) "Value(s) - comma or space separated" else "Value(s) 1 / 0 - comma or space separated",
            w.values, { vm.writeForm = w.copy(values = it) }, Modifier.fillMaxWidth(), number = false)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = w.base1, onCheckedChange = { vm.writeForm = w.copy(base1 = it) }); Spacer(Modifier.width(8.dp))
            Text("PLC addresses (base 1)", fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = w.closeOnOk, onCheckedChange = { vm.writeForm = w.copy(closeOnOk = it) }); Spacer(Modifier.width(8.dp))
            Text("Close dialog on \"Response ok\"", fontSize = 13.sp)
        }
        Text("Result", fontSize = 11.sp)
        Text(if (res.isEmpty()) "-" else res, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            color = if (res.startsWith("✗")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
}

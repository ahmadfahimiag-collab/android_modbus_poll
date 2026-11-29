package com.example.modbuspoll

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Mono2 = FontFamily.Monospace
private val POLL_FCS = listOf("1 - Coils", "2 - Discrete inputs", "3 - Holding regs", "4 - Input regs")

/** Several independent polls on the same bus (different slave IDs and/or address ranges), plus a write panel. */
@Composable fun PollScreen(vm: MainViewModel) {
    val connected by vm.connected.collectAsState()
    val note by vm.note.collectAsState()
    val items = vm.pollItems
    val sel = vm.selectedPoll.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val cur = items.getOrNull(sel)

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(items) { i, p ->
                val run = vm.pollRunning[p.id] == true
                val err = run && vm.pollStates[p.id]?.lastError != null
                FilterChip(selected = i == sel, onClick = { vm.selectedPoll = i },
                    label = { Text((if (run) (if (err) "⚠ " else "▶ ") else "") + p.name) })
            }
            item { AssistChip(onClick = { vm.addPoll(cur) }, label = { Text("+ Add poll") }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(enabled = connected, onClick = { vm.startAllPolls() }) { Text("Start all", fontSize = 12.sp) }
            OutlinedButton(onClick = { vm.stopAllPolls() }) { Text("Stop all", fontSize = 12.sp) }
            if (items.size > 1 && cur != null) TextButton(onClick = { vm.removePoll(cur.id) }) { Text("Delete this poll", fontSize = 12.sp) }
        }
        if (cur != null) PollEditor(vm, cur, connected, Modifier.weight(1f))
        if (note.isNotEmpty()) Text(note, fontSize = 12.sp)
        WritePanel(vm, cur, connected)
    }
}

@Composable private fun PollEditor(vm: MainViewModel, cur: PollItem, connected: Boolean, modifier: Modifier) {
    val f = cur.form
    fun set(n: PollForm) = vm.updatePoll(cur.id) { it.copy(form = n) }
    val running = vm.pollRunning[cur.id] == true
    val st = vm.pollStates[cur.id] ?: PollState()
    val d = vm.pollDefs[cur.id]
    val off = if (f.base1) 1 else 0
    var edit by remember(cur.id) { mutableStateOf<Int?>(null) }
    var editText by remember(cur.id) { mutableStateOf("") }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Field("Poll name", cur.name, { n -> vm.updatePoll(cur.id) { it.copy(name = n) } }, Modifier.fillMaxWidth(), number = false)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Slave ID", f.unit, { set(f.copy(unit = it)) }, Modifier.weight(1f))
            Choice("FC", POLL_FCS, f.fc, { set(f.copy(fc = it)) }, Modifier.weight(2f).align(Alignment.CenterVertically))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Address", f.addr, { set(f.copy(addr = it)) }, Modifier.weight(1f))
            Field("Quantity (regs)", f.qty, { set(f.copy(qty = it)) }, Modifier.weight(1f))
            Field("Scan ms", f.interval, { set(f.copy(interval = it)) }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Choice("Type", DType.values().map { it.name }, f.type, { set(f.copy(type = it)) }, Modifier.weight(1f))
            Choice("Order", Order.values().map { it.name }, f.order, { set(f.copy(order = it)) }, Modifier.weight(1f))
            Switch(checked = f.base1, onCheckedChange = { set(f.copy(base1 = it)) }); Text("base 1", fontSize = 12.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = connected, onClick = { if (running) vm.stopPoll(cur.id) else vm.startPoll(cur.id) }) { Text(if (running) "Stop" else "Start") }
            Text("OK ${st.ok}  Err ${st.err}  ${st.lastMs} ms", fontFamily = Mono2, fontSize = 12.sp)
        }
        if (st.lastError != null) Text("⚠ ${st.lastError}", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        if (running) Text("Changes to this poll apply after Stop / Start.", fontSize = 11.sp)
        HorizontalDivider()

        val cells: List<String> = when {
            d == null -> emptyList()
            d.fc <= 2 -> st.values.map { it.toString() }
            else -> Codec.format(st.values, d.type, d.order)
        }
        val step = if (d == null || d.fc <= 2) 1 else d.type.regs
        val writable = d != null && (d.fc == 1 || d.fc == 3)
        if (writable) Text("Tap a row to write that value (FC05 / FC06 / FC16). More options: Write panel below.", fontSize = 11.sp)
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(cells) { i, v ->
                Row(Modifier.fillMaxWidth().clickable(enabled = writable) { edit = i; editText = v }.padding(vertical = 6.dp, horizontal = 4.dp)) {
                    Text("${(d?.addr ?: 0) + i * step + off}", fontFamily = Mono2, modifier = Modifier.width(80.dp))
                    Text(v, fontFamily = Mono2, modifier = Modifier.weight(1f))
                    if (writable) Text("✎", fontSize = 12.sp)
                }
                HorizontalDivider()
            }
        }
    }
    val e = edit
    if (e != null && d != null) AlertDialog(
        onDismissRequest = { edit = null },
        title = { Text("Write unit ${d.unit}, address ${d.addr + e * (if (d.fc <= 2) 1 else d.type.regs) + off}") },
        text = { Field("Value (${if (d.fc == 1) "0/1" else d.type.name})", editText, { editText = it }, number = false) },
        confirmButton = { TextButton(onClick = { vm.writeCell(d, e, editText); edit = null }) { Text("Write") } },
        dismissButton = { TextButton(onClick = { edit = null }) { Text("Cancel") } })
}

/** Write to any slave ID / address with FC05, FC06, FC15 or FC16 – independent of the polls. */
@Composable private fun WritePanel(vm: MainViewModel, cur: PollItem?, connected: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    val w = vm.writeForm
    val res by vm.writeNote.collectAsState()
    val isReg = w.fc.startsWith("06") || w.fc.startsWith("16")
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("✎ Write  (FC05 · FC06 · FC15 · FC16)", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(if (open) "▾" else "▸")
        }
        if (open) Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Slave ID", w.unit, { vm.writeForm = w.copy(unit = it) }, Modifier.weight(1f))
                Choice("FC", WRITE_FCS, w.fc, { vm.writeForm = w.copy(fc = it) }, Modifier.weight(2f).align(Alignment.CenterVertically))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Field("Address", w.addr, { vm.writeForm = w.copy(addr = it) }, Modifier.weight(1f))
                Switch(checked = w.base1, onCheckedChange = { vm.writeForm = w.copy(base1 = it) }); Text("base 1", fontSize = 12.sp)
            }
            if (isReg) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Type", DType.values().map { it.name }, w.type, { vm.writeForm = w.copy(type = it) }, Modifier.weight(1f))
                Choice("Order", Order.values().map { it.name }, w.order, { vm.writeForm = w.copy(order = it) }, Modifier.weight(1f))
            }
            Field(if (isReg) "Value(s) – comma or space separated" else "Value(s) 1/0 – comma or space separated",
                w.values, { vm.writeForm = w.copy(values = it) }, Modifier.fillMaxWidth(), number = false)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = connected, onClick = { vm.writeNow(w) }) { Text("Write") }
                OutlinedButton(enabled = cur != null, onClick = {
                    cur?.let { c -> vm.writeForm = w.copy(unit = c.form.unit, addr = c.form.addr, type = c.form.type, order = c.form.order, base1 = c.form.base1) }
                }) { Text("Fill from selected poll", fontSize = 12.sp) }
            }
            if (res.isNotEmpty()) Text(res, fontSize = 13.sp)
        }
    }
}

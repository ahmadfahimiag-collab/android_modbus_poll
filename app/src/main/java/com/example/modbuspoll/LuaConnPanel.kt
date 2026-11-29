package com.example.modbuspoll

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Connection" panel of the Script tab: the graphical settings of the Lua environment. Scripts use these values
 * when they call mb.connect() without arguments (and as defaults for mb.connect{...}). Independent of the Connect tab.
 */
@Composable fun LuaConnPanel(vm: MainViewModel) {
    val env by vm.scriptEnv.collectAsState()
    val devices by vm.devices.collectAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    val f = vm.luaConn
    val formats = (COMMON_FORMATS + f.format).distinct()

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(env, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(if (open) "Connection ▾" else "Connection ▸", fontSize = 12.sp)
        }
        if (open) Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Used by mb.connect() and as defaults for mb.connect{...}. Independent of the Connect tab.", fontSize = 12.sp)
            OutlinedButton(onClick = { vm.refresh() }) { Text("Scan USB devices") }
            Row(Modifier.fillMaxWidth().clickable { vm.luaConn = f.copy(adapter = "") }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = f.adapter.isBlank(), onClick = { vm.luaConn = f.copy(adapter = "") })
                Text("First adapter found")
            }
            devices.forEach { d ->
                val id = "%04X:%04X".format(d.device.vendorId, d.device.productId)
                val label = "${LuaEnv.chipOf(d)}  $id"
                Row(Modifier.fillMaxWidth().clickable { vm.luaConn = f.copy(adapter = id) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = f.adapter.contains(id), onClick = { vm.luaConn = f.copy(adapter = id) })
                    Text(label)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Baud", f.baud, { vm.luaConn = f.copy(baud = it) }, Modifier.weight(1f))
                Field("Slave ID", f.id, { vm.luaConn = f.copy(id = it) }, Modifier.weight(1f))
            }
            Choice("Data format", formats, f.format, { vm.luaConn = f.copy(format = it) }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Timeout ms", f.timeout, { vm.luaConn = f.copy(timeout = it) }, Modifier.weight(1f))
                Field("Retries", f.retries, { vm.luaConn = f.copy(retries = it) }, Modifier.weight(1f))
                Field("Delay ms", f.delay, { vm.luaConn = f.copy(delay = it) }, Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = f.rts, onCheckedChange = { vm.luaConn = f.copy(rts = it) }); Spacer(Modifier.width(8.dp))
                Text("RTS direction control", fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.luaConnect() }) { Text("Connect") }
                OutlinedButton(onClick = { vm.luaDisconnect() }) { Text("Disconnect") }
                OutlinedButton(onClick = { vm.luaApply() }) { Text("Apply") }
            }
        }
    }
}

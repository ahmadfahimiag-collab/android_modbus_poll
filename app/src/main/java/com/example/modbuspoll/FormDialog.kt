package com.example.modbuspoll

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Graphical "Script settings" dialog requested from Lua. */
@Composable fun FormDialog(vm: MainViewModel) {
    val req by vm.form.collectAsState()
    req?.let { r ->
        val vals = remember(r) { mutableStateMapOf<String, String>().apply { r.fields.forEach { put(it.key, it.default) } } }
        AlertDialog(
            onDismissRequest = { vm.answerForm(null) },
            title = { Text(r.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (r.message.isNotEmpty()) Text(r.message)
                    r.fields.forEach { f ->
                        when (f.type) {
                            "bool" -> Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = vals[f.key] == "true", onCheckedChange = { vals[f.key] = it.toString() })
                                Spacer(Modifier.width(8.dp)); Text(f.label)
                            }
                            "choice" -> Choice(f.label, f.options, vals[f.key] ?: "", { vals[f.key] = it }, Modifier.fillMaxWidth())
                            else -> Field(f.label, vals[f.key] ?: "", { vals[f.key] = it }, Modifier.fillMaxWidth(), number = f.type == "number")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.answerForm(vals.toMap()) }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { vm.answerForm(null) }) { Text("Cancel") } })
    }
}

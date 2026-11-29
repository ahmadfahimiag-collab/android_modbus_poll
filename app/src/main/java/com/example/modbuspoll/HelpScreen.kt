package com.example.modbuspoll

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class HelpBlock(val code: Boolean, val text: String)
data class HelpSection(val title: String, val blocks: List<HelpBlock>)

/** assets/help.md: "## Title" starts a section, ```lua fences are code, other lines are text. */
fun parseHelp(src: String): List<HelpSection> {
    val out = mutableListOf<HelpSection>()
    var title: String? = null
    var blocks = mutableListOf<HelpBlock>()
    val para = StringBuilder(); val code = StringBuilder(); var inCode = false
    fun flushPara() { if (para.isNotBlank()) blocks += HelpBlock(false, para.toString().trim()); para.clear() }
    fun flushSection() { flushPara(); title?.let { out += HelpSection(it, blocks) }; blocks = mutableListOf() }
    for (line in src.lines()) {
        when {
            line.startsWith("```") -> {
                if (inCode) { blocks += HelpBlock(true, code.toString().trimEnd()); code.clear(); inCode = false }
                else { flushPara(); inCode = true }
            }
            inCode -> code.appendLine(line)
            line.startsWith("## ") -> { flushSection(); title = line.removePrefix("## ").trim() }
            line.isBlank() -> flushPara()
            else -> { if (para.isNotEmpty()) para.append('\n'); para.append(line) }
        }
    }
    flushSection()
    return out
}

@Composable fun HelpScreen(vm: MainViewModel, onInsert: () -> Unit) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val sections = remember { parseHelp(ctx.assets.open("help.md").bufferedReader().use { it.readText() }) }
    var query by rememberSaveable { mutableStateOf("") }
    var open by remember { mutableStateOf(setOf<Int>()) }
    val q = query.trim().lowercase()
    val shown = sections.withIndex().filter { (_, s) ->
        q.isEmpty() || s.title.lowercase().contains(q) || s.blocks.any { it.text.lowercase().contains(q) }
    }
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Search help (float, connect, bits, ui.form …)") })
        LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.index }) { (idx, sec) ->
                val expanded = q.isNotEmpty() || idx in open
                Text((if (expanded) "▾  " else "▸  ") + sec.title, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    modifier = Modifier.fillMaxWidth().clickable { open = if (idx in open) open - idx else open + idx }.padding(vertical = 12.dp))
                if (expanded) sec.blocks.forEach { b ->
                    if (!b.code) Text(b.text, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
                    else Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Column(Modifier.padding(8.dp)) {
                            Text(b.text, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                            Row {
                                TextButton(onClick = { clip.setText(AnnotatedString(b.text)) }) { Text("Copy") }
                                TextButton(onClick = { vm.insertSnippet(b.text); onInsert() }) { Text("Insert into script") }
                            }
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

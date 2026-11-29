package com.example.modbuspoll

import kotlinx.coroutines.CompletableDeferred

/** One input of a "Script settings" dialog. type: text | number | bool | choice (bool values are "true"/"false"). */
data class FormField(val key: String, val label: String, val type: String, val default: String, val options: List<String> = emptyList())

/** A dialog requested by a script (ui.form, mb.connect(), ui.message, ui.confirm). result = null when cancelled. */
data class FormReq(val title: String, val message: String, val fields: List<FormField>, val result: CompletableDeferred<Map<String, String>?>)

/** Remembers the last values entered in script dialogs (stored in the Lua workspace file, not in the Poll workspace). */
interface SettingsStore {
    fun loadSettings(key: String): Map<String, String>
    fun saveSettings(key: String, values: Map<String, String>)
}

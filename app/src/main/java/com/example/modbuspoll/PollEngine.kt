package com.example.modbuspoll

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** One poll "window" (like a Modbus Poll window): its own slave ID, function, range, scan rate, timeout and retries. */
data class PollDef(
    val unit: Int = 1, val fc: Int = 3, val addr: Int = 0, val qty: Int = 10,
    val intervalMs: Long = 1000, val type: DType = DType.U16, val order: Order = Order.ABCD,
    val timeoutMs: Int = 1000, val retries: Int = 0
)

/** Counters are per poll: Tx = ok + err (like "Tx = 523: Err = 0" in Modbus Poll). */
data class PollState(
    val values: List<Int> = emptyList(), val ok: Int = 0, val err: Int = 0,
    val lastError: String? = null, val lastMs: Long = 0
)

class PollEngine(private val m: ModbusMaster, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(PollState())
    val state: StateFlow<PollState> = _state
    private var job: Job? = null

    fun start(def: PollDef) {
        stop()
        job = scope.launch {
            while (isActive) {
                val t0 = System.currentTimeMillis()
                try {
                    val v = if (def.fc <= 2) m.readBits(def.unit, def.fc, def.addr, def.qty, def.timeoutMs, def.retries).map { if (it) 1 else 0 }
                            else m.readRegs(def.unit, def.fc, def.addr, def.qty, def.timeoutMs, def.retries)
                    _state.update { it.copy(values = v, ok = it.ok + 1, lastError = null, lastMs = System.currentTimeMillis() - t0) }
                } catch (e: ModbusException) {
                    _state.update { it.copy(err = it.err + 1, lastError = e.message, lastMs = System.currentTimeMillis() - t0) }
                }
                delay((def.intervalMs - (System.currentTimeMillis() - t0)).coerceAtLeast(0))
            }
        }
    }

    fun stop() { job?.cancel(); job = null }

    fun resetCounters() { _state.update { it.copy(ok = 0, err = 0, lastError = null) } }
}

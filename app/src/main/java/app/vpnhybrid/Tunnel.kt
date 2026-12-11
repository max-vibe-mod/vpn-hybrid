package app.vpnhybrid

import io.nekohasekai.libbox.CommandClient
import kotlinx.coroutines.flow.MutableStateFlow

object Tunnel {
    enum class Phase { Idle, Connecting, Connected, Error }

    val phase = MutableStateFlow(Phase.Idle)
    val error = MutableStateFlow("")
    val note = MutableStateFlow("")
    val uplink = MutableStateFlow(0L)
    val downlink = MutableStateFlow(0L)
    val upTotal = MutableStateFlow(0L)
    val downTotal = MutableStateFlow(0L)
    val delays = MutableStateFlow<Map<String, Int>>(emptyMap())
    val activeTag = MutableStateFlow("auto")
    val connectedAt = MutableStateFlow(0L)
    val log = MutableStateFlow<List<String>>(emptyList())
    val spyHit = MutableStateFlow<SpyHit?>(null)

    @Volatile var client: CommandClient? = null

    fun markConnected() {
        connectedAt.value = System.currentTimeMillis()
        phase.value = Phase.Connected
        error.value = ""
    }

    fun markIdle() {
        connectedAt.value = 0L
        uplink.value = 0L
        downlink.value = 0L
        spyHit.value = null
        if (phase.value != Phase.Error) phase.value = Phase.Idle
    }

    fun fail(message: String) {
        connectedAt.value = 0L
        uplink.value = 0L
        downlink.value = 0L
        spyHit.value = null
        error.value = FaultText.explain(message)
        phase.value = Phase.Error
    }

    fun pushLog(line: String) {
        log.value = (log.value + line).takeLast(40)
    }

    fun select(tag: String) {
        Thread {
            runCatching { client?.selectOutbound("proxy", tag) }
        }.start()
    }

    fun retest() {
        Thread {
            runCatching { client?.urlTest("auto") }
        }.start()
    }
}

package com.getquickness.quickness

internal enum class ProxyPhase {
    STOPPED,
    STARTING,
    LISTENING,
    ERROR,
}

internal data class ProxyLogLine(
    val time: String,
    val message: String,
    val isError: Boolean = false,
)

internal data class ProxyUiState(
    val phase: ProxyPhase = ProxyPhase.STOPPED,
    val workerUrl: String = "",
    val uploadBytesPerSecond: Long = 0,
    val downloadBytesPerSecond: Long = 0,
    val activeConnections: Int = 0,
    val logs: List<ProxyLogLine> = emptyList(),
)

package com.jlegg.sikiliza

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class Entry(
    val id: Long,
    val time: Long,
    val swahili: String,
    val english: String,
    val error: String? = null,
)

/** Shared state between the background service and the screen. */
object LiveState {
    enum class Command { REPEAT_LAST }

    val running = MutableStateFlow(false)
    val level = MutableStateFlow(0f)
    val status = MutableStateFlow("Press START to begin")
    val pending = MutableStateFlow(0)
    val entries = MutableStateFlow<List<Entry>>(emptyList())
    val commands = MutableSharedFlow<Command>(extraBufferCapacity = 8)

    fun add(e: Entry) {
        entries.update { (it + e).takeLast(500) }
    }

    fun clear() {
        entries.value = emptyList()
    }
}

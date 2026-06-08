package de.sync.app.server.slot

typealias SlotService = de.sync.app.server.SlotService

data class BusyInterval(
    val start: Long,
    val end: Long,
)

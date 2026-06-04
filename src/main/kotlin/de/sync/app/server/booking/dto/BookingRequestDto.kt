package de.sync.app.server.booking.dto

data class BookingRequestDto(
    val title: String?,
    val startTime: Long?,
    val endTime: Long?,
    val sharedCalendarId: String?,
    val description: String? = null,
    val locationName: String? = null,
    val slotId: String? = null
)

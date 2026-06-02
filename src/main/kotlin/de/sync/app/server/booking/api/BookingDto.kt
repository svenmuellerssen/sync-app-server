package de.sync.app.server.booking.api

data class CreateBookingRequest(
    val title: String,
    val startTime: Long,
    val endTime: Long,
    val sharedCalendarId: String,
    val description: String? = null,
    val locationName: String? = null,
)

data class BookingCreateResponseDto(
    val bookingId: String,
)

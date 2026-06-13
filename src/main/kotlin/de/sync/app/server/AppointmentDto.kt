package de.sync.app.server

/**
 * Request DTO for uploading a single appointment from client.
 * Used by AppointmentService.processBatch() and tests.
 */
data class AppointmentDtoRequest(
    val syncId: String,
    val title: String,
    val dtStart: Long,
    val dtEnd: Long,
    val allDay: Boolean = false,
    val timezone: String = "UTC",
    val description: String? = null,
    val locationName: String? = null,
    val rrule: String? = null,
    val lastUpdatedAt: Long,
    val calendarName: String? = null,
    val calendarAccountType: String? = null,
    val calendarAccountName: String? = null,
    val sharedCalendarId: String? = null,
    val attendees: List<AttendeeDto> = emptyList(),
    val reminders: List<ReminderDto> = emptyList(),
)

/**
 * Batch upload request DTO for controller endpoint.
 */
data class AppointmentBatchRequest(
    val appointments: List<AppointmentDtoRequest>,
)

/**
 * Response DTO for manifest download (appointments to sync to client).
 */
data class AppointmentDtoResponse(
    val syncId: String,
    val title: String,
    val dtStart: Long,
    val dtEnd: Long,
    val allDay: Boolean = false,
    val timezone: String = "UTC",
    val description: String? = null,
    val locationName: String? = null,
    val rrule: String? = null,
    val lastUpdatedAt: Long,
    val calendarName: String? = null,
    val sharedCalendarId: String? = null,
    val attendees: List<AttendeeDto> = emptyList(),
    val reminders: List<ReminderDto> = emptyList(),
)

/**
 * Attendee information for appointments.
 */
data class AttendeeDto(
    val attendeeId: String,
    val displayName: String? = null,
    val email: String? = null,
)

/**
 * Reminder information for appointments.
 */
data class ReminderDto(
    val type: String, // e.g. "DISPLAY", "EMAIL"
    val minutesBeforeStart: Long,
)

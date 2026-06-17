package de.sync.app.server.appointment.domain

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.stereotype.Component

@Component
class AppointmentEventProjector(
    private val objectMapper: ObjectMapper
) {

    // Old signature for backward compatibility with existing code
    fun projectFromEvents(events: List<AppointmentEvent>): AppointmentProjection? {
        if (events.isEmpty()) {
            return null
        }
        // Create dummy stream for old calls
        val dummyStream = AppointmentEventStream(
            appointmentId = events[0].appointmentId,
            accountName = events[0].accountName ?: "",
            eventCount = events.size,
            createdAt = events.minOf { it.timestamp }
        )
        return projectFromEvents(dummyStream, events)
    }

    // New signature for tests
    fun projectFromEvents(stream: AppointmentEventStream, events: List<AppointmentEvent>): AppointmentProjection? {
        if (events.isEmpty()) {
            return null
        }

        val sortedEvents = events.sortedBy { it.timestamp }
        var projection: AppointmentProjection? = null

        for (event in sortedEvents) {
            when (event.eventType) {
                AppointmentEventType.APPOINTMENT_CREATED.name -> {
                    // APPI-4: Enforce required fields (title, startTime, endTime) for APPOINTMENT_CREATED
                    if (event.title.isNullOrBlank()) {
                        throw IllegalArgumentException("APPOINTMENT_CREATED event requires 'title' field for appointmentId: ${event.appointmentId}")
                    }
                    if (event.startTime == null) {
                        throw IllegalArgumentException("APPOINTMENT_CREATED event requires 'startTime' field for appointmentId: ${event.appointmentId}")
                    }
                    if (event.endTime == null) {
                        throw IllegalArgumentException("APPOINTMENT_CREATED event requires 'endTime' field for appointmentId: ${event.appointmentId}")
                    }

                    projection = AppointmentProjection(
                        appointmentId = event.appointmentId,
                        syncId = event.syncId,  // Store device's unique ID
                        title = event.title,
                        startTime = event.startTime,
                        endTime = event.endTime,
                        description = event.description,
                        locationName = event.locationName,
                        accountName = event.accountName,
                        sharedCalendarId = event.sharedCalendarId,
                        attendees = emptyList(),
                        deleted = false,
                        isSharedCalendar = event.isSharedCalendar  // Reconstruct from event
                    )
                }
                AppointmentEventType.APPOINTMENT_UPDATED.name -> {
                    if (projection != null) {
                        projection = projection.copy(
                            title = event.title ?: projection.title,
                            startTime = event.startTime ?: projection.startTime,
                            endTime = event.endTime ?: projection.endTime,
                            description = event.description ?: projection.description,
                            locationName = event.locationName ?: projection.locationName,
                            isSharedCalendar = event.isSharedCalendar  // Preserve from event if provided
                        )
                    }
                }
                AppointmentEventType.APPOINTMENT_DELETED.name -> {
                    if (projection != null) {
                        projection = projection.copy(deleted = true)
                    }
                    // If no projection exists yet (APPOINTMENT_DELETED as first event), return null
                    // This is valid for tombstone pattern - deleted appointments have no active projection
                }
                AppointmentEventType.ATTENDEE_ADDED.name -> {
                    if (projection != null && event.attendeeId != null) {
                        val attendee = mapOf(
                            "attendeeId" to event.attendeeId,
                            "displayName" to event.displayName
                        )
                        projection = projection.copy(
                            attendees = projection.attendees + attendee
                        )
                    }
                }
                AppointmentEventType.ATTENDEE_REMOVED.name -> {
                    if (projection != null && event.attendeeId != null) {
                        projection = projection.copy(
                            attendees = projection.attendees.filter { (it as? Map<*, *>)?.get("attendeeId") != event.attendeeId }
                        )
                    }
                }
                else -> {}
            }
        }

        return projection
    }
}

data class AppointmentProjection(
    val appointmentId: String,
    val syncId: String? = null,  // Device's unique appointment ID (from events)
    val title: String?,
    val startTime: Long?,
    val endTime: Long?,
    val description: String?,
    val locationName: String?,
    val accountName: String?,
    val sharedCalendarId: String?,
    val attendees: List<Map<String, Any?>> = emptyList(),
    val deleted: Boolean = false,
    val isSharedCalendar: Boolean = false  // Flag from client: true if shared calendar, false if personal
)

package de.sync.app.server.appointment.service

import de.sync.app.server.appointment.domain.AppointmentEvent
import de.sync.app.server.appointment.domain.AppointmentEventRepository
import de.sync.app.server.appointment.domain.AppointmentEventType
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * Service layer for Appointment event sourcing.
 * Handles business logic for creating, updating, and deleting appointments
 * by emitting granular AppointmentEvent nodes to Neo4j.
 *
 * Never directly mutates appointment state. All changes flow through
 * AppointmentEvent emission and are replayed via AppointmentEventProjector.
 */
@Service
class AppointmentEventService(
    val appointmentEventRepository: AppointmentEventRepository
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    /**
     * Create a new appointment by emitting APPOINTMENT_CREATED event.
     * Validates that startTime < endTime.
     */
    fun createAppointment(
        appointmentId: String,
        accountName: String,
        sharedCalendarId: String,
        title: String,
        startTime: Long,
        endTime: Long,
        description: String? = null,
        locationName: String? = null,
        isSharedCalendar: Boolean = false
    ): AppointmentEvent {
        require(startTime < endTime) { "startTime must be before endTime" }

        val event = AppointmentEvent(
            eventId = "evt-${System.nanoTime()}",
            eventType = AppointmentEventType.APPOINTMENT_CREATED.name,
            appointmentId = appointmentId,
            timestamp = System.currentTimeMillis(),
            title = title,
            startTime = startTime,
            endTime = endTime,
            description = description,
            locationName = locationName,
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            isSharedCalendar = isSharedCalendar
        )
        return appointmentEventRepository.save(event)
    }

    /**
     * Add attendees to an appointment by emitting ATTENDEE_ADDED events.
     */
    fun addAttendees(
        appointmentId: String,
        accountName: String,
        sharedCalendarId: String,
        attendees: List<Pair<String, String>>, // Pair<contactId, displayName>
        isSharedCalendar: Boolean = false
    ): List<AppointmentEvent> {
        return attendees.map { (contactId, displayName) ->
            val event = AppointmentEvent(
                eventId = "evt-${System.nanoTime()}",
                eventType = AppointmentEventType.ATTENDEE_ADDED.name,
                appointmentId = appointmentId,
                timestamp = System.currentTimeMillis(),
                attendeeId = contactId,
                displayName = displayName,
                accountName = accountName,
                sharedCalendarId = sharedCalendarId,
                isSharedCalendar = isSharedCalendar
            )
            appointmentEventRepository.save(event)
        }
    }

    /**
     * Remove attendees from an appointment by emitting ATTENDEE_REMOVED events.
     * Logs warning if attendee does not exist in current projection.
     * Note: Existence validation is deferred to controller/projection level.
     */
    fun removeAttendees(
        appointmentId: String,
        accountName: String,
        sharedCalendarId: String,
        attendeeIds: List<String>,
        isSharedCalendar: Boolean = false
    ): List<AppointmentEvent> {
        return attendeeIds.map { attendeeId ->
            val event = AppointmentEvent(
                eventId = "evt-${System.nanoTime()}",
                eventType = AppointmentEventType.ATTENDEE_REMOVED.name,
                appointmentId = appointmentId,
                timestamp = System.currentTimeMillis(),
                attendeeId = attendeeId,
                accountName = accountName,
                sharedCalendarId = sharedCalendarId,
                isSharedCalendar = isSharedCalendar
            )
            appointmentEventRepository.save(event)
        }
    }

    /**
     * Delete an appointment by emitting APPOINTMENT_DELETED event.
     */
    fun deleteAppointment(
        appointmentId: String,
        accountName: String,
        sharedCalendarId: String,
        isSharedCalendar: Boolean = false
    ): AppointmentEvent {
        val event = AppointmentEvent(
            eventId = "evt-${System.nanoTime()}",
            eventType = AppointmentEventType.APPOINTMENT_DELETED.name,
            appointmentId = appointmentId,
            timestamp = System.currentTimeMillis(),
            accountName = accountName,
            sharedCalendarId = sharedCalendarId,
            isSharedCalendar = isSharedCalendar
        )
        return appointmentEventRepository.save(event)
    }
}

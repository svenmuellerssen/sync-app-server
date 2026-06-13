package de.sync.app.server.appointment.domain

import java.util.Optional

/**
 * Abstract repository interface for AppointmentEvent domain model.
 * Adapter layer for services still using the old interface.
 */
interface AppointmentEventRepository {
    fun save(event: AppointmentEvent): AppointmentEvent
    fun findById(eventId: String): Optional<AppointmentEvent>
    fun findByAppointmentId(appointmentId: String): List<AppointmentEvent>
    fun findByAccountName(accountName: String): List<AppointmentEvent>
    fun findByAccountNameAndSharedCalendarId(accountName: String, sharedCalendarId: String): List<AppointmentEvent>
    fun findBySharedCalendarId(sharedCalendarId: String): List<AppointmentEvent>
    fun findBySyncId(syncId: String): List<AppointmentEvent>
    fun findByContentHash(contentHash: String): List<AppointmentEvent>
    fun findAll(): List<AppointmentEvent>
    fun deleteAll()
}

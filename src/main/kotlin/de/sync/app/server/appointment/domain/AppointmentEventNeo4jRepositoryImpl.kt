package de.sync.app.server.appointment.domain

import org.springframework.stereotype.Component

// Adapter: Adapt new Spring Data Repository interface to old abstract interface
@Component
class AppointmentEventRepositoryAdapter(
    private val neo4jRepository: AppointmentEventNeo4jRepository
) : AppointmentEventRepository {
    override fun save(event: AppointmentEvent): AppointmentEvent = neo4jRepository.save(event)
    override fun findById(eventId: String) = neo4jRepository.findById(eventId)
    override fun findByAppointmentId(appointmentId: String) = neo4jRepository.findByAppointmentId(appointmentId)
    override fun findByAccountName(accountName: String) = neo4jRepository.findByAccountName(accountName)
    override fun findByAccountNameAndSharedCalendarId(accountName: String, sharedCalendarId: String) = neo4jRepository.findByAccountNameAndSharedCalendarId(accountName, sharedCalendarId)
    override fun findBySharedCalendarId(sharedCalendarId: String) = neo4jRepository.findBySharedCalendarId(sharedCalendarId)
    override fun findBySyncId(syncId: String) = neo4jRepository.findBySyncId(syncId)
    override fun findByContentHash(contentHash: String) = neo4jRepository.findByContentHash(contentHash)
    override fun findAll() = neo4jRepository.findAll()
    override fun deleteAll() = neo4jRepository.deleteAll()
}



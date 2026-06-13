package de.sync.app.server.appointment.domain

import org.springframework.data.neo4j.repository.Neo4jRepository
import org.springframework.data.neo4j.repository.query.Query
import org.springframework.stereotype.Repository

/**
 * Spring Data Neo4j Repository for persisting AppointmentEvent entities.
 * Queries directly on AppointmentEvent nodes (stream-based organization handled at service layer).
 */
@Repository
interface AppointmentEventNeo4jRepository : Neo4jRepository<AppointmentEvent, String> {

    @Query("MATCH (e:AppointmentEvent {appointmentId: \$appointmentId}) RETURN e ORDER BY e.timestamp ASC")
    fun findByAppointmentId(appointmentId: String): List<AppointmentEvent>

    @Query("MATCH (e:AppointmentEvent {accountName: \$accountName}) RETURN e ORDER BY e.timestamp ASC")
    fun findByAccountName(accountName: String): List<AppointmentEvent>

    @Query("MATCH (event:AppointmentEvent {accountName: \$accountName, sharedCalendarId: \$sharedCalendarId}) RETURN event ORDER BY event.timestamp ASC")
    fun findByAccountNameAndSharedCalendarId(accountName: String, sharedCalendarId: String): List<AppointmentEvent>

    @Query("MATCH (event:AppointmentEvent {sharedCalendarId: \$sharedCalendarId}) RETURN event ORDER BY event.timestamp ASC")
    fun findBySharedCalendarId(sharedCalendarId: String): List<AppointmentEvent>

    @Query("MATCH (e:AppointmentEvent {syncId: \$syncId}) RETURN e")
    fun findBySyncId(syncId: String): List<AppointmentEvent>

    @Query("MATCH (e:AppointmentEvent {contentHash: \$contentHash}) RETURN e")
    fun findByContentHash(contentHash: String): List<AppointmentEvent>
}


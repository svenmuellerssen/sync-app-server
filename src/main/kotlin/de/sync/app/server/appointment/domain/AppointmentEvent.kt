package de.sync.app.server.appointment.domain

import org.springframework.data.neo4j.core.schema.Id
import org.springframework.data.neo4j.core.schema.Node
import org.springframework.data.neo4j.core.schema.Property
import org.springframework.data.neo4j.core.schema.Relationship
import java.util.UUID

enum class AppointmentEventType {
    APPOINTMENT_CREATED,
    APPOINTMENT_UPDATED,
    APPOINTMENT_DELETED,
    ATTENDEE_ADDED,
    ATTENDEE_REMOVED,
}

@Node("AppointmentEvent")
data class AppointmentEvent(
    @Id
    val eventId: String = UUID.randomUUID().toString(),
    
    @Property
    val eventType: String,
    
    @Property
    val appointmentId: String,

    @Property
    val syncId: String? = null,  // Device's unique appointment ID
    
    @Property
    val contentHash: String? = null,  // SHA-256 hash for deduplication
    
    @Property
    val lastUpdatedAt: Long? = null,  // Device's last update timestamp
    
    @Property
    val timestamp: Long = System.currentTimeMillis(),
    
    // APPOINTMENT_CREATED & APPOINTMENT_UPDATED Properties
    @Property
    val title: String? = null,
    
    @Property
    val startTime: Long? = null,
    
    @Property
    val endTime: Long? = null,
    
    @Property
    val description: String? = null,
    
    @Property
    val locationName: String? = null,
    
    // APPOINTMENT_CREATED only
    @Property
    val accountName: String? = null,
    
    @Property
    val sharedCalendarId: String? = null,

    // Shared calendar detection from client
    @Property
    val isSharedCalendar: Boolean = false,

    // ATTENDEE_ADDED, ATTENDEE_REMOVED Properties
    @Property
    val attendeeId: String? = null,

    @Property
    val displayName: String? = null,

    @Property
    val contactId: String? = null,
    
    @Relationship(type = "HAS_EVENT", direction = Relationship.Direction.OUTGOING)
    val stream: AppointmentEventStream? = null
) {
    
    // Computed property for type enum access
    val type: AppointmentEventType
        get() = AppointmentEventType.valueOf(eventType)
    
    // Convenience properties for backward compatibility with tests expecting Maps
    val payload: Map<String, Any>
        get() {
            val map = mutableMapOf<String, Any>()
            map["timestamp"] = timestamp  // Always include timestamp
            map["isSharedCalendar"] = isSharedCalendar  // Always include isSharedCalendar
            title?.let { map["title"] = it }
            startTime?.let { map["startTime"] = it }
            endTime?.let { map["endTime"] = it }
            description?.let { map["description"] = it }
            locationName?.let { map["locationName"] = it }
            accountName?.let { map["accountName"] = it }
            sharedCalendarId?.let { map["sharedCalendarId"] = it }
            attendeeId?.let { map["attendeeId"] = it }
            displayName?.let { map["displayName"] = it }
            contactId?.let { map["contactId"] = it }
            return map
        }
    
    val metadata: Map<String, Any>
        get() = sharedCalendarId?.let { mapOf("sharedCalendarId" to it) } ?: emptyMap()
}

package de.sync.app.server.booking.domain

import org.springframework.data.neo4j.core.schema.Id
import org.springframework.data.neo4j.core.schema.Node
import org.springframework.data.neo4j.core.schema.Property
import java.util.UUID

enum class BookingEventType {
    BOOKING_CREATED,
    BOOKING_UPDATED,
    BOOKING_DELETED,
    MESSAGE_ADDED,
    MESSAGE_EDITED,
    MESSAGE_DELETED,
    INVITEE_CREATED,
    INVITEE_REMOVED,
    CONTACT_DELETED,
}

@Node("BookingEvent")
data class BookingEvent(
    @Id
    val eventId: String = UUID.randomUUID().toString(),
    
    @Property
    val eventType: String,
    
    @Property
    val bookingId: String,
    
    @Property
    val timestamp: Long = System.currentTimeMillis(),
    
    // BOOKING_CREATED & BOOKING_UPDATED Properties
    @Property
    val title: String? = null,
    
    @Property
    val startTime: Long? = null,
    
    @Property
    val endTime: Long? = null,
    
    @Property
    val duration: Long? = null,
    
    // BOOKING_CREATED & optional in BOOKING_UPDATED
    @Property
    val description: String? = null,
    
    @Property
    val locationName: String? = null,
    
    // BOOKING_CREATED only
    @Property
    val accountName: String? = null,
    
    @Property
    val sharedCalendarId: String? = null
) {
    
    // Computed property for backward compatibility with tests
    val type: BookingEventType
        get() = BookingEventType.valueOf(eventType)
    
    // Convenience properties for backward compatibility with tests expecting Maps
    val payload: Map<String, Any>
        get() {
            val map = mutableMapOf<String, Any>()
            title?.let { map["title"] = it }
            startTime?.let { map["startTime"] = it }
            endTime?.let { map["endTime"] = it }
            duration?.let { map["duration"] = it }
            description?.let { map["description"] = it }
            locationName?.let { map["locationName"] = it }
            accountName?.let { map["accountName"] = it }
            sharedCalendarId?.let { map["sharedCalendarId"] = it }
            return map
        }
    
    val metadata: Map<String, Any>
        get() = sharedCalendarId?.let { mapOf("sharedCalendarId" to it) } ?: emptyMap()
}

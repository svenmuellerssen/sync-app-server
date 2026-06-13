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
    ATTENDEE_CREATED,
    ATTENDEE_REMOVED,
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
    val sharedCalendarId: String? = null,

    // MESSAGE_ADDED, MESSAGE_EDITED, MESSAGE_DELETED Properties
    @Property
    val messageId: String? = null,

    @Property
    val content: String? = null,

    @Property
    val senderName: String? = null,

    @Property
    val createdAt: Long? = null,

    @Property
    val editedAt: Long? = null,

    // INVITEE_CREATED, INVITEE_REMOVED Properties
    @Property
    val inviteeId: String? = null,

    @Property
    val displayName: String? = null,

    @Property
    val contactId: String? = null
) {
    
    // Computed property for backward compatibility with tests
    val type: BookingEventType
        get() = BookingEventType.valueOf(eventType)
    
    // Alias for attendeeId (new terminology, same as inviteeId)
    val attendeeId: String?
        get() = inviteeId
    
    // Convenience properties for backward compatibility with tests expecting Maps
    val payload: Map<String, Any>
        get() {
            val map = mutableMapOf<String, Any>()
            map["timestamp"] = timestamp  // Always include timestamp
            title?.let { map["title"] = it }
            startTime?.let { map["startTime"] = it }
            endTime?.let { map["endTime"] = it }
            duration?.let { map["duration"] = it }
            description?.let { map["description"] = it }
            locationName?.let { map["locationName"] = it }
            accountName?.let { map["accountName"] = it }
            sharedCalendarId?.let { map["sharedCalendarId"] = it }
            messageId?.let { map["messageId"] = it }
            content?.let { map["content"] = it }
            senderName?.let { map["senderName"] = it }
            createdAt?.let { map["createdAt"] = it }
            editedAt?.let { map["editedAt"] = it }
            inviteeId?.let { map["inviteeId"] = it }
            displayName?.let { map["displayName"] = it }
            contactId?.let { map["contactId"] = it }
            return map
        }
    
    val metadata: Map<String, Any>
        get() = sharedCalendarId?.let { mapOf("sharedCalendarId" to it) } ?: emptyMap()
}

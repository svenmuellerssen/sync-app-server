package de.sync.app.server.booking.domain

import org.springframework.stereotype.Component

data class Booking(
    val bookingId: String,
    val title: String,
    val startTime: Long,
    val endTime: Long,
    val sharedCalendarId: String,
    val accountName: String,
    val description: String? = null,
    val locationName: String? = null,
    val isDeleted: Boolean = false,
    val messages: List<BookingMessage> = emptyList(),
    val attendees: List<BookingAttendee> = emptyList(),
)

data class BookingMessage(
    val messageId: String,
    val content: String,
    val senderName: String,
    val createdAt: Long,
    val editedAt: Long? = null,
)

data class BookingAttendee(
    val attendeeId: String,
    val contactId: String?,
    val displayName: String,
)

@Component
class BookingEventProjector {
    
    fun projectFromEvents(events: List<BookingEvent>): Booking {
        if (events.isEmpty()) {
            throw IllegalArgumentException("Cannot project from empty events")
        }
        
        var booking: Booking? = null
        
        for (event in events) {
            when (event.eventType) {
                "BOOKING_CREATED" -> {
                    booking = Booking(
                        bookingId = event.bookingId,
                        title = event.title ?: throw IllegalStateException("BOOKING_CREATED requires title"),
                        startTime = event.startTime ?: throw IllegalStateException("BOOKING_CREATED requires startTime"),
                        endTime = event.endTime ?: throw IllegalStateException("BOOKING_CREATED requires endTime"),
                        sharedCalendarId = event.sharedCalendarId ?: throw IllegalStateException("BOOKING_CREATED requires sharedCalendarId"),
                        accountName = event.accountName ?: throw IllegalStateException("BOOKING_CREATED requires accountName"),
                        description = event.description,
                        locationName = event.locationName,
                    )
                }
                "BOOKING_UPDATED" -> {
                    if (booking != null) {
                        booking = booking.copy(
                            title = event.title ?: booking.title,
                            startTime = event.startTime ?: booking.startTime,
                            endTime = event.endTime ?: booking.endTime,
                            description = event.description,
                            locationName = event.locationName,
                        )
                    }
                }
                "BOOKING_DELETED" -> {
                    if (booking != null) {
                        booking = booking.copy(isDeleted = true)
                    }
                }
                "MESSAGE_ADDED" -> {
                    if (booking != null) {
                        val message = BookingMessage(
                            messageId = event.payload["messageId"] as String,
                            content = event.payload["content"] as String,
                            senderName = event.payload["senderName"] as String,
                            createdAt = event.payload["createdAt"] as Long,
                        )
                        booking = booking.copy(messages = booking.messages + message)
                    }
                }
                "MESSAGE_EDITED" -> {
                    if (booking != null && event.messageId != null) {
                        val msgId = event.messageId
                        booking = booking.copy(
                            messages = booking.messages.map { msg ->
                                if (msg.messageId == msgId) {
                                    msg.copy(
                                        content = event.content ?: msg.content,
                                        editedAt = event.editedAt
                                    )
                                } else msg
                            }
                        )
                    }
                }
                "MESSAGE_DELETED" -> {
                    if (booking != null) {
                        val messageId = event.payload["messageId"] as String
                        booking = booking.copy(
                            messages = booking.messages.filter { it.messageId != messageId }
                        )
                    }
                }
                "INVITEE_CREATED" -> {
                    if (booking != null) {
                        val attendee = BookingAttendee(
                            attendeeId = event.payload["inviteeId"] as String,
                            contactId = event.payload["contactId"] as? String,
                            displayName = event.payload["displayName"] as String,
                        )
                        booking = booking.copy(attendees = booking.attendees + attendee)
                    }
                }
                "INVITEE_REMOVED" -> {
                    if (booking != null) {
                        val attendeeId = event.payload["inviteeId"] as String
                        booking = booking.copy(
                            attendees = booking.attendees.filter { it.attendeeId != attendeeId }
                        )
                    }
                }
                "ATTENDEE_CREATED" -> {
                    if (booking != null) {
                        val attendee = BookingAttendee(
                            attendeeId = event.attendeeId ?: event.payload["attendeeId"] as String,
                            contactId = event.contactId ?: event.payload["contactId"] as? String,
                            displayName = event.displayName ?: event.payload["displayName"] as String,
                        )
                        booking = booking.copy(attendees = booking.attendees + attendee)
                    }
                }
                "ATTENDEE_REMOVED" -> {
                    if (booking != null) {
                        val attendeeId = event.attendeeId ?: event.payload["attendeeId"] as String
                        booking = booking.copy(
                            attendees = booking.attendees.filter { it.attendeeId != attendeeId }
                        )
                    }
                }
                else -> {}
            }
        }
        
        return booking ?: throw IllegalStateException("No BOOKING_CREATED event found")
    }
}

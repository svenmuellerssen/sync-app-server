package de.sync.app.server.booking.domain

/**
 * Abstract repository interface for BookingEvent domain model.
 * Implementations must persist events to a backing store (Neo4j, in-memory, etc).
 */
interface BookingEventRepository {
    fun save(event: BookingEvent): BookingEvent
    fun findById(eventId: String): BookingEvent?
    fun findByBookingId(bookingId: String): List<BookingEvent>
    fun findByAccountNameAndSharedCalendarId(accountName: String, sharedCalendarId: String): List<BookingEvent>
}

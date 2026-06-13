package de.sync.app.server.booking.domain

import java.util.*

/**
 * Abstract repository interface for BookingEvent domain model.
 * Implementations must persist events to a backing store (Neo4j, in-memory, etc).
 */
interface BookingEventRepository {
    fun save(event: BookingEvent): BookingEvent
    fun findById(eventId: String): Optional<BookingEvent>
    fun findByBookingId(bookingId: String): List<BookingEvent>
    fun findByAccountName(accountName: String): List<BookingEvent>
    fun findByAccountNameAndSharedCalendarId(accountName: String, sharedCalendarId: String): List<BookingEvent>
    fun findBySharedCalendarId(sharedCalendarId: String): List<BookingEvent>
    fun findOverlappingBookings(sharedCalendarId: String, startTime: Long, endTime: Long): List<BookingEvent>
    fun findOverlappingBookingsExcluding(sharedCalendarId: String, startTime: Long, endTime: Long, excludeBookingId: String): List<BookingEvent>
    fun linkInviteeEventToContactProjection(eventId: String, accountName: String, lookupKey: String)
}

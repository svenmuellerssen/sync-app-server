package de.sync.app.server.booking.service

import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.booking.domain.BookingEventRepository
import de.sync.app.server.booking.domain.BookingEventNeo4jRepository
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component
import java.util.*

/**
 * Caching wrapper around BookingEventRepository.
 * Applies caching at the service level (where AOP works properly).
 */
@Component
class CachingBookingEventRepository(
    private val neo4jRepository: BookingEventNeo4jRepository
) : BookingEventRepository {

    override fun save(event: BookingEvent): BookingEvent {
        return neo4jRepository.save(event)
    }

    @Cacheable(value = arrayOf("bookingEventById"), key = "#eventId")
    override fun findById(eventId: String): Optional<BookingEvent> {
        return neo4jRepository.findById(eventId)
    }

    override fun findByBookingId(bookingId: String): List<BookingEvent> {
        return neo4jRepository.findByBookingId(bookingId)
    }

    override fun findByAccountName(accountName: String): List<BookingEvent> {
        return neo4jRepository.findByAccountName(accountName)
    }

    override fun findByAccountNameAndSharedCalendarId(accountName: String, sharedCalendarId: String): List<BookingEvent> {
        return neo4jRepository.findByAccountNameAndSharedCalendarId(accountName, sharedCalendarId)
    }

    override fun findBySharedCalendarId(sharedCalendarId: String): List<BookingEvent> {
        return neo4jRepository.findBySharedCalendarId(sharedCalendarId)
    }

    override fun findOverlappingBookings(sharedCalendarId: String, startTime: Long, endTime: Long): List<BookingEvent> {
        return neo4jRepository.findOverlappingBookings(sharedCalendarId, startTime, endTime)
    }

    override fun findOverlappingBookingsExcluding(sharedCalendarId: String, startTime: Long, endTime: Long, excludeBookingId: String): List<BookingEvent> {
        return neo4jRepository.findOverlappingBookingsExcluding(sharedCalendarId, startTime, endTime, excludeBookingId)
    }

    override fun linkInviteeEventToContactProjection(eventId: String, accountName: String, lookupKey: String) {
        neo4jRepository.linkInviteeEventToContactProjection(eventId, accountName, lookupKey)
    }
}

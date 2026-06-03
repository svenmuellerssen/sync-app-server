package de.sync.app.server.booking.domain

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Adapter that bridges the domain BookingEventRepository interface
 * with the Spring Data Neo4j BookingEventNeo4jRepository.
 *
 * This allows BookingEventService to work with the abstract interface
 * while still persisting to Neo4j through Spring Data.
 */
@Configuration
class BookingEventRepositoryAdapter {

    @Bean
    fun bookingEventRepository(neo4jRepository: BookingEventNeo4jRepository): BookingEventRepository {
        return BookingEventRepositoryImpl(neo4jRepository)
    }

    private class BookingEventRepositoryImpl(
        private val neo4jRepository: BookingEventNeo4jRepository
    ) : BookingEventRepository {

        override fun save(event: BookingEvent): BookingEvent {
            return neo4jRepository.save(event)
        }

        override fun findById(eventId: String): BookingEvent? {
            return neo4jRepository.findById(eventId).orElse(null)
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

        override fun findOverlappingBookings(sharedCalendarId: String, startTime: Long, endTime: Long): List<BookingEvent> {
            return neo4jRepository.findOverlappingBookings(sharedCalendarId, startTime, endTime)
        }

        override fun findOverlappingBookingsExcluding(sharedCalendarId: String, startTime: Long, endTime: Long, excludeBookingId: String): List<BookingEvent> {
            return neo4jRepository.findOverlappingBookingsExcluding(sharedCalendarId, startTime, endTime, excludeBookingId)
        }
    }
}

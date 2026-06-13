package de.sync.app.server.booking.domain

import org.springframework.data.neo4j.repository.Neo4jRepository
import org.springframework.data.neo4j.repository.query.Query
import org.springframework.stereotype.Repository

/**
 * Spring Data Neo4j Repository for persisting BookingEvent entities.
 * Queries directly on BookingEvent nodes (stream-based organization handled at service layer).
 *
 * All query methods are explicitly defined with @Query to ensure
 * proper Cypher generation.
 */
@Repository
interface BookingEventNeo4jRepository : Neo4jRepository<BookingEvent, String> {

    @Query("MATCH (e:BookingEvent {bookingId: \$bookingId}) RETURN e ORDER BY e.timestamp ASC")
    fun findByBookingId(bookingId: String): List<BookingEvent>

    @Query("MATCH (e:BookingEvent {accountName: \$accountName}) RETURN e ORDER BY e.timestamp ASC")
    fun findByAccountName(accountName: String): List<BookingEvent>

    @Query("MATCH (event:BookingEvent {accountName: \$accountName, sharedCalendarId: \$sharedCalendarId}) RETURN event ORDER BY event.timestamp ASC")
    fun findByAccountNameAndSharedCalendarId(accountName: String, sharedCalendarId: String): List<BookingEvent>

    @Query("MATCH (event:BookingEvent {sharedCalendarId: \$sharedCalendarId}) RETURN event ORDER BY event.timestamp ASC")
    fun findBySharedCalendarId(sharedCalendarId: String): List<BookingEvent>

    @Query("""
        MATCH (event:BookingEvent)
        WHERE event.sharedCalendarId = ${'$'}sharedCalendarId
        AND event.eventType = 'BOOKING_CREATED'
        AND NOT EXISTS {
            MATCH (deleted:BookingEvent {bookingId: event.bookingId, eventType: 'BOOKING_DELETED'})
        }
        AND event.endTime > ${'$'}startTime AND event.startTime < ${'$'}endTime
        RETURN event
    """)
    fun findOverlappingBookings(sharedCalendarId: String, startTime: Long, endTime: Long): List<BookingEvent>

    @Query("""
        MATCH (e:BookingEvent {eventType: 'BOOKING_CREATED'})
        WHERE e.sharedCalendarId = ${'$'}calendarId
        AND e.bookingId <> ${'$'}excludeBookingId
        AND NOT EXISTS {
            MATCH (d:BookingEvent {bookingId: e.bookingId, eventType: 'BOOKING_DELETED'})
        }
        AND e.startTime <= ${'$'}endTime AND e.endTime >= ${'$'}startTime
        RETURN e
    """)
    fun findOverlappingBookingsExcluding(
        calendarId: String,
        startTime: Long,
        endTime: Long,
        excludeBookingId: String
    ): List<BookingEvent>

    @Query("""
        MATCH (e:BookingEvent {eventId: ${'$'}eventId})
        MATCH (c:ContactProjection {accountName: ${'$'}accountName, lookupKey: ${'$'}lookupKey})
        WHERE c.deletedAt IS NULL
        WITH e, c
        ORDER BY c.projectedAt DESC
        WITH e, head(collect(c)) AS latest
        WHERE latest IS NOT NULL
        MERGE (e)-[:HAS_CONTACT_PROJECTION]->(latest)
    """)
    fun linkInviteeEventToContactProjection(eventId: String, accountName: String, lookupKey: String)
}

/**
 * Neo4j Repository for BookingEventStream (aggregation root for events).
 * Provides stream-level queries for administrative purposes.
 */
@Repository
interface BookingEventStreamNeo4jRepository : Neo4jRepository<BookingEventStream, String> {

    @Query("MATCH (stream:BookingEventStream {bookingId: \$bookingId}) RETURN stream")
    fun findByBookingId(bookingId: String): BookingEventStream?

    @Query("MATCH (stream:BookingEventStream {accountName: \$accountName}) RETURN stream")
    fun findByAccountName(accountName: String): List<BookingEventStream>
}

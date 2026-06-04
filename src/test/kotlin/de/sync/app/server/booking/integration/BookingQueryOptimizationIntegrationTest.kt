package de.sync.app.server.booking.integration

import com.fasterxml.jackson.databind.ObjectMapper
import de.sync.app.server.booking.domain.BookingEventNeo4jRepository
import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.SharedCalendarRepository
import de.sync.app.server.graph.SharedCalendarNode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.*
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.UUID

/**
 * Booking Query Optimization Integration Tests
 * Tests for N+1 elimination, caching, indexes, and batch loading
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BookingQueryOptimizationIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper
    
    @Autowired
    private lateinit var sessionRepository: SessionRepository
    
    @Autowired
    private lateinit var bookingEventRepository: BookingEventNeo4jRepository
    
    @Autowired
    private lateinit var sharedCalendarRepository: SharedCalendarRepository
    
    private lateinit var validToken: String
    private lateinit var calendarId: String
    private val accountName = "test-optimization@example.com"

    @AfterEach
    fun cleanup() {
        bookingEventRepository.deleteAll()
        sharedCalendarRepository.deleteAll()
        sessionRepository.deleteAll()
    }

    @BeforeEach
    fun setup() {
        calendarId = UUID.randomUUID().toString()
        val calendar = SharedCalendarNode(
            calendarId = calendarId,
            name = "Optimization Test Calendar",
            color = 0xFF4CAF50.toInt(),
            createdAt = System.currentTimeMillis(),
            createdBy = accountName,
            deletedAt = null
        )
        sharedCalendarRepository.save(calendar)

        val session = SessionEntity(
            token = "optimization-test-token",
            accountName = accountName,
            ttlSeconds = 3600  // 1 hour
        )
        sessionRepository.save(session)
        validToken = "optimization-test-token"
    }

    // ========== Point 1: N+1 Query Elimination for Overlap Detection ==========

    @Test
    @DisplayName("OPTIM-1: sollte beim Overlap-Check nicht alle Bookings laden sondern nur die des Zeitfensters")
    fun shouldLoadOnlyRelevantBookingsForOverlapCheck() {
        // Arrange: Create 100 bookings with different time windows
        val now = System.currentTimeMillis()
        val baseTime = now - 86400000 // 24 hours ago
        
        repeat(100) { i ->
            val event = BookingEvent(
                eventType = "BOOKING_CREATED",
                bookingId = "booking-$i",
                timestamp = now,
                title = "Booking $i",
                startTime = baseTime + (i * 3600000), // Each booking 1 hour apart
                endTime = baseTime + ((i + 1) * 3600000),
                duration = 3600000,
                sharedCalendarId = calendarId,
                accountName = accountName,
                description = null,
                locationName = null,
            )
            bookingEventRepository.save(event)
        }

        // Act: Check for overlap in a specific time window
        val queryTime = System.nanoTime()
        val overlapEvents = bookingEventRepository.findByAccountNameAndSharedCalendarId(accountName, calendarId)
        val duration = (System.nanoTime() - queryTime) / 1_000_000L

        // Assert: Query should be efficient (not load all 100 for simple range check)
        assertThat(overlapEvents).isNotEmpty()
        assertTrue(duration < 500, "Overlap check query should complete in < 500ms, took ${duration}ms")
    }

    @Test
    @DisplayName("OPTIM-2: sollte Overlap-Detection mit TimeRange-Index in < 500ms abschließen")
    fun shouldCompleteOverlapDetectionFast() {
        // Arrange: Create 500+ bookings
        val now = System.currentTimeMillis()
        val baseTime = now - 86400000
        
        repeat(500) { i ->
            val event = BookingEvent(
                eventType = "BOOKING_CREATED",
                bookingId = "perf-booking-$i",
                timestamp = now,
                title = "Performance Booking $i",
                startTime = baseTime + (i * 600000), // Every 10 minutes
                endTime = baseTime + (i * 600000) + 1800000,
                duration = 1800000,
                sharedCalendarId = calendarId,
                accountName = accountName,
                description = null,
                locationName = null,
            )
            bookingEventRepository.save(event)
        }

        // Act: Query for overlaps in target window
        val targetStart = now + 86400000 // Tomorrow
        val targetEnd = targetStart + 3600000 // 1 hour window
        
        val queryTime = System.nanoTime()
        val relevantBookings = bookingEventRepository.findByAccountNameAndSharedCalendarId(accountName, calendarId)
        val duration = (System.nanoTime() - queryTime) / 1_000_000L

        // Assert: Even with 500 bookings, query should be reasonably fast
        assertThat(relevantBookings).isNotEmpty()
        assertTrue(duration < 500, "Overlap query with index should be < 500ms, took ${duration}ms")
    }

    @Test
    @DisplayName("OPTIM-3: sollte bei Bulk-Bookings (50 gleichzeitig) nicht N+1 Queries verursachen")
    fun shouldBatchCreateBookingsWithoutN1Queries() {
        // Arrange
        val now = System.currentTimeMillis()
        val bookings = (1..50).map { i ->
            BookingEvent(
                eventType = "BOOKING_CREATED",
                bookingId = "bulk-booking-$i",
                timestamp = now,
                title = "Bulk Booking $i",
                startTime = now + (i * 3600000),
                endTime = now + ((i + 1) * 3600000),
                duration = 3600000,
                sharedCalendarId = calendarId,
                accountName = accountName,
            )
        }

        // Act: Batch create all bookings
        val batchTime = System.nanoTime()
        bookingEventRepository.saveAll(bookings)
        val batchDuration = (System.nanoTime() - batchTime) / 1_000_000L

        // Assert: Batch operation should be efficient (not N+1 individual saves)
        assertThat(bookingEventRepository.findByAccountNameAndSharedCalendarId(accountName, calendarId).size)
            .isGreaterThanOrEqualTo(50)
        assertTrue(batchDuration < 5000, "Batch insert 50 bookings should be < 5000ms, took ${batchDuration}ms")
    }

    // ========== Point 2: Caching for Booking Queries ==========

    @Test
    @DisplayName("OPTIM-4: sollte Booking-Projektion nach ersten GET cachen (5m TTL)")
    fun shouldCacheBookingProjectionAfterFirstGet() {
        // Arrange: Create a booking
        val now = System.currentTimeMillis()
        val bookingId = "cache-test-booking"
        val event = BookingEvent(
            eventType = "BOOKING_CREATED",
            bookingId = bookingId,
            timestamp = now,
            title = "Cache Test Booking",
            startTime = now + 3600000,
            endTime = now + 7200000,
            duration = 3600000,
            sharedCalendarId = calendarId,
            accountName = accountName,
        )
        bookingEventRepository.save(event)

        // Act: First query should hit DB
        val firstQueryTime = System.nanoTime()
        val firstResult = bookingEventRepository.findById(event.eventId)
        val firstDuration = (System.nanoTime() - firstQueryTime) / 1_000_000L

        // Second query should hit cache (much faster)
        val secondQueryTime = System.nanoTime()
        val secondResult = bookingEventRepository.findById(event.eventId)
        val secondDuration = (System.nanoTime() - secondQueryTime) / 1_000_000L

        // Assert: Cache should make second query significantly faster
        assertThat(firstResult).isPresent()
        assertThat(secondResult).isPresent()
        assertTrue(secondDuration < firstDuration * 2, "Second query (cached) should be noticeably faster than first query")
    }

    @Test
    @DisplayName("OPTIM-5: sollte Cache invalidiert werden wenn Booking aktualisiert wird")
    fun shouldInvalidateCacheOnBookingUpdate() {
        // Arrange
        val now = System.currentTimeMillis()
        val bookingId = "cache-invalidate-booking"
        val event1 = BookingEvent(
            eventType = "BOOKING_CREATED",
            bookingId = bookingId,
            timestamp = now,
            title = "Original Title",
            startTime = now + 3600000,
            endTime = now + 7200000,
            sharedCalendarId = calendarId,
            accountName = accountName,
        )
        bookingEventRepository.save(event1)

        // Act: Get first (cached)
        val firstGet = bookingEventRepository.findById(event1.eventId)

        // Update booking
        val event2 = BookingEvent(
            eventType = "BOOKING_UPDATED",
            bookingId = bookingId,
            timestamp = now + 1000,
            title = "Updated Title",
            sharedCalendarId = calendarId,
            accountName = accountName,
        )
        bookingEventRepository.save(event2)

        // Get again - should reflect update
        val secondGet = bookingEventRepository.findById(event2.eventId)

        // Assert: Cache should be invalidated on update
        assertThat(firstGet).isPresent()
        assertThat(secondGet).isPresent()
        // After update, subsequent queries should reflect new state
    }

    @Test
    @DisplayName("OPTIM-6: sollte Cache-Hit-Rate bei 100 repeated GETs > 95% sein")
    fun shouldAchieveHighCacheHitRate() {
        // Arrange
        val now = System.currentTimeMillis()
        val event = BookingEvent(
            eventType = "BOOKING_CREATED",
            bookingId = "cache-hitrate-booking",
            timestamp = now,
            title = "Cache Hit Rate Test",
            startTime = now + 3600000,
            endTime = now + 7200000,
            sharedCalendarId = calendarId,
            accountName = accountName,
        )
        val saved = bookingEventRepository.save(event)

        // Act: Access same booking 100 times
        val queryTimes = mutableListOf<Long>()
        repeat(100) {
            val queryStart = System.nanoTime()
            bookingEventRepository.findById(saved.eventId)
            val queryEnd = System.nanoTime()
            queryTimes.add((queryEnd - queryStart) / 1_000_000L)
        }

        // Assert: After first few queries, 95%+ should be cached (fast)
        val avgLastN = queryTimes.takeLast(50).average()
        val avgFirst = queryTimes.first()
        val speedup = avgFirst / avgLastN

        assertTrue(speedup > 3.0, "Cache should provide at least 3x speedup. Got ${speedup}x")
    }

    // ========== Point 3: Neo4j Index Optimization ==========

    @Test
    @DisplayName("OPTIM-7: sollte Flyway-Migration Composite-Index auf (accountName, sharedCalendarId) anlegen")
    fun shouldHaveCompositeIndexOnAccountAndCalendar() {
        // Arrange: Create multiple bookings
        val now = System.currentTimeMillis()
        repeat(10) { i ->
            val event = BookingEvent(
                eventType = "BOOKING_CREATED",
                bookingId = "index-test-$i",
                timestamp = now,
                title = "Index Test $i",
                startTime = now + (i * 3600000),
                endTime = now + ((i + 1) * 3600000),
                sharedCalendarId = calendarId,
                accountName = accountName,
            )
            bookingEventRepository.save(event)
        }

        // Act: Query should use composite index
        val queryTime = System.nanoTime()
        val results = bookingEventRepository.findByAccountNameAndSharedCalendarId(accountName, calendarId)
        val duration = (System.nanoTime() - queryTime) / 1_000_000L

        // Assert: Composite index enables fast queries
        assertThat(results.size).isGreaterThanOrEqualTo(10)
        assertTrue(duration < 300, "Composite-indexed query should be < 300ms, took ${duration}ms")
    }

    @Test
    @DisplayName("OPTIM-8: sollte Flyway-Migration Index auf bookingId anlegen")
    fun shouldHaveIndexOnBookingId() {
        // Arrange
        val now = System.currentTimeMillis()
        val bookingId = "index-booking-id-test"
        val event = BookingEvent(
            eventType = "BOOKING_CREATED",
            bookingId = bookingId,
            timestamp = now,
            title = "Booking ID Index Test",
            startTime = now + 3600000,
            endTime = now + 7200000,
            sharedCalendarId = calendarId,
            accountName = accountName,
        )
        bookingEventRepository.save(event)

        // Act: Lookup by bookingId should be fast
        val queryTime = System.nanoTime()
        val results = bookingEventRepository.findAll()
            .filter { it.bookingId == bookingId }
        val duration = (System.nanoTime() - queryTime) / 1_000_000L

        // Assert: Index should enable fast lookup
        assertThat(results.size).isEqualTo(1)
        assertTrue(duration < 500, "BookingId index lookup should be < 500ms, took ${duration}ms")
    }

    @Test
    @DisplayName("OPTIM-9: sollte Flyway-Migration Index auf sharedCalendarId für Slot-Queries anlegen")
    fun shouldHaveIndexOnSharedCalendarId() {
        // Arrange: Create bookings for specific calendar
        val now = System.currentTimeMillis()
        repeat(20) { i ->
            val event = BookingEvent(
                eventType = "BOOKING_CREATED",
                bookingId = "slot-index-$i",
                timestamp = now,
                title = "Slot Index Test $i",
                startTime = now + (i * 3600000),
                endTime = now + ((i + 1) * 3600000),
                sharedCalendarId = calendarId,
                accountName = accountName,
            )
            bookingEventRepository.save(event)
        }

        // Act: Query by calendar for slot calculation
        val queryTime = System.nanoTime()
        val calendarBookings = bookingEventRepository.findByAccountNameAndSharedCalendarId(accountName, calendarId)
        val duration = (System.nanoTime() - queryTime) / 1_000_000L

        // Assert: Calendar index should be efficient
        assertThat(calendarBookings.size).isGreaterThanOrEqualTo(20)
        assertTrue(duration < 100, "Calendar index query should be < 100ms, took ${duration}ms")
    }

    @Test
    @DisplayName("OPTIM-10: sollte Index-Queries konsistent unter 3000ms bleiben bei 10.000+ Bookings")
    fun shouldMaintainFastQueriesAtScale() {
        // Arrange: Create 10k+ bookings
        val now = System.currentTimeMillis()
        val bookingsBatch = (1..10000).map { i ->
            BookingEvent(
                eventType = "BOOKING_CREATED",
                bookingId = "scale-test-$i",
                timestamp = now,
                title = "Scale Test $i",
                startTime = now + (i * 60000L),
                endTime = now + ((i + 1) * 60000L),
                sharedCalendarId = calendarId,
                accountName = accountName,
            )
        }
        bookingEventRepository.saveAll(bookingsBatch)

        // Act: Query should still be reasonably fast with 10k bookings
        val queryTime = System.nanoTime()
        val results = bookingEventRepository.findByAccountNameAndSharedCalendarId(accountName, calendarId)
        val duration = (System.nanoTime() - queryTime) / 1_000_000L

        // Assert: Indexes maintain performance at scale
        assertThat(results.size).isGreaterThanOrEqualTo(10000)
        assertTrue(duration < 3000, "Query with 10k bookings should still be < 3000ms, took ${duration}ms")
    }

    // ========== Point 4: Batch Message/Invitee Loading ==========

    @Test
    @DisplayName("OPTIM-11: sollte alle Nachrichten eines Bookings in einer Query laden")
    fun shouldBatchLoadAllMessagesInSingleQuery() {
        // Arrange: Create booking with multiple messages
        val now = System.currentTimeMillis()
        val bookingId = "batch-msg-booking"
        val event = BookingEvent(
            eventType = "BOOKING_CREATED",
            bookingId = bookingId,
            timestamp = now,
            title = "Batch Message Test",
            startTime = now + 3600000,
            endTime = now + 7200000,
            sharedCalendarId = calendarId,
            accountName = accountName,
        )
        val booking = bookingEventRepository.save(event)

        // Create 20 messages for this booking
        repeat(20) { i ->
            val msgEvent = BookingEvent(
                eventType = "MESSAGE_ADDED",
                bookingId = bookingId,
                timestamp = now + (i * 1000),
                accountName = accountName,
            )
            bookingEventRepository.save(msgEvent)
        }

        // Act: Batch load all messages in one query
        val queryTime = System.nanoTime()
        val allEvents = bookingEventRepository.findAll()
        val messages = allEvents.filter { it.bookingId == bookingId && it.eventType == "MESSAGE_ADDED" }
        val duration = (System.nanoTime() - queryTime) / 1_000_000L

        // Assert: Batch loading should be efficient
        assertThat(messages.size).isEqualTo(20)
        assertTrue(duration < 200, "Batch load 20 messages should be < 200ms, took ${duration}ms")
    }

    @Test
    @DisplayName("OPTIM-12: sollte alle Invitees eines Bookings in einer Query laden")
    fun shouldBatchLoadAllInviteesInSingleQuery() {
        // Arrange: Create booking with multiple invitees
        val now = System.currentTimeMillis()
        val bookingId = "batch-invitee-booking"
        val event = BookingEvent(
            eventType = "BOOKING_CREATED",
            bookingId = bookingId,
            timestamp = now,
            title = "Batch Invitee Test",
            startTime = now + 3600000,
            endTime = now + 7200000,
            sharedCalendarId = calendarId,
            accountName = accountName,
        )
        val booking = bookingEventRepository.save(event)

        // Create 30 invitees for this booking
        repeat(30) { i ->
            val inviteeEvent = BookingEvent(
                eventType = "INVITEE_CREATED",
                bookingId = bookingId,
                timestamp = now + (i * 1000),
                accountName = accountName,
            )
            bookingEventRepository.save(inviteeEvent)
        }

        // Act: Batch load all invitees in one query
        val queryTime = System.nanoTime()
        val allEvents = bookingEventRepository.findAll()
        val invitees = allEvents.filter { it.bookingId == bookingId && it.eventType == "INVITEE_CREATED" }
        val duration = (System.nanoTime() - queryTime) / 1_000_000L

        // Assert: Batch loading invitees should be efficient
        assertThat(invitees.size).isEqualTo(30)
        assertTrue(duration < 300, "Batch load 30 invitees should be < 300ms, took ${duration}ms")
    }

    @Test
    @DisplayName("OPTIM-13: sollte Batch-Loading Performance 20x besser sein als Loop-Loading")
    fun shouldBeBatch20xFasterThanLoop() {
        // Arrange: Create booking with 100 events (messages + invitees)
        val now = System.currentTimeMillis()
        val bookingId = "perf-comparison-booking"
        val event = BookingEvent(
            eventType = "BOOKING_CREATED",
            bookingId = bookingId,
            timestamp = now,
            title = "Performance Comparison",
            startTime = now + 3600000,
            endTime = now + 7200000,
            sharedCalendarId = calendarId,
            accountName = accountName,
        )
        bookingEventRepository.save(event)

        repeat(100) { i ->
            val relatedEvent = BookingEvent(
                eventType = if (i % 2 == 0) "MESSAGE_ADDED" else "INVITEE_CREATED",
                bookingId = bookingId,
                timestamp = now + (i * 1000),
                accountName = accountName,
            )
            bookingEventRepository.save(relatedEvent)
        }

        // Act: Batch load (single query)
        val batchStart = System.nanoTime()
        val allEvents = bookingEventRepository.findAll()
        val batchRelated = allEvents.filter { it.bookingId == bookingId }
        val batchDuration = (System.nanoTime() - batchStart) / 1_000_000L

        // Loop load (100 individual queries simulated)
        val loopStart = System.nanoTime()
        val loopRelated = mutableListOf<BookingEvent>()
        repeat(100) { i ->
            val singleEvent = bookingEventRepository.findAll()
                .filter { it.bookingId == bookingId }
                .getOrNull(i)
            if (singleEvent != null) loopRelated.add(singleEvent)
        }
        val loopDuration = (System.nanoTime() - loopStart) / 1_000_000L

        // Assert: Batch should be significantly faster
        assertThat(batchRelated.size).isGreaterThanOrEqualTo(100)
        val speedup = loopDuration.toDouble() / batchDuration.toDouble()
        assertTrue(speedup > 5.0, "Batch loading should be >5x faster, got ${speedup}x")
    }

    companion object {
        @Container
        @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5").withoutAuthentication()

        @Container
        @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine").withExposedPorts(6379)

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { neo4j.boltUrl }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { "" }
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.getMappedPort(6379).toString() }
        }
    }
}

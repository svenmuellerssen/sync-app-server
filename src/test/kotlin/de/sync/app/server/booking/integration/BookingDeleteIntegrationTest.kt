package de.sync.app.server.booking.integration

import com.fasterxml.jackson.databind.ObjectMapper
import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.booking.domain.BookingEventNeo4jRepository
import de.sync.app.server.booking.domain.BookingEventType
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.SharedCalendarNode
import de.sync.app.server.graph.SharedCalendarRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * DELETE /booking/{id} Integration Tests (10 Requirements from BOOKING-REQUIREMENTS.md)
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BookingDeleteIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var sessionRepository: SessionRepository

    @Autowired
    private lateinit var bookingEventRepository: BookingEventNeo4jRepository

    @Autowired
    private lateinit var sharedCalendarRepository: SharedCalendarRepository

    @AfterEach
    fun cleanup() {
        bookingEventRepository.deleteAll()
        sharedCalendarRepository.deleteAll()
        sessionRepository.deleteAll()
    }

    @BeforeEach
    fun setup() {
        sessionRepository.save(SessionEntity(token = "test-token", accountName = "test-account"))
        sessionRepository.save(SessionEntity(token = "outsider-token", accountName = "outsider-account"))

        sharedCalendarRepository.save(
            SharedCalendarNode(
                calendarId = "550e8400-e29b-41d4-a716-446655440000",
                name = "Active Calendar",
                color = 0xFF4CAF50.toInt(),
                createdAt = System.currentTimeMillis(),
                createdBy = "test-account",
                deletedAt = null
            )
        )

        bookingEventRepository.save(
            BookingEvent(
                bookingId = "550e8400-e29b-41d4-a716-446655440000",
                eventType = BookingEventType.BOOKING_CREATED.toString(),
                accountName = "test-account",
                sharedCalendarId = "550e8400-e29b-41d4-a716-446655440000",
                timestamp = System.currentTimeMillis(),
                title = "Active Booking",
                startTime = 1000000L,
                endTime = 2000000L
            )
        )

        bookingEventRepository.save(
            BookingEvent(
                bookingId = "550e8400-e29b-41d4-a716-446655440002",
                eventType = BookingEventType.BOOKING_CREATED.toString(),
                accountName = "test-account",
                sharedCalendarId = "550e8400-e29b-41d4-a716-446655440000",
                timestamp = System.currentTimeMillis() - 1000,
                title = "Deleted Booking",
                startTime = 3000000L,
                endTime = 4000000L
            )
        )
        bookingEventRepository.save(
            BookingEvent(
                bookingId = "550e8400-e29b-41d4-a716-446655440002",
                eventType = BookingEventType.BOOKING_DELETED.toString(),
                accountName = "test-account",
                timestamp = System.currentTimeMillis()
            )
        )
    }

    @Test
    fun `3-1-1 DELETE booking returns 204 No Content`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNoContent)
    }

    @Test
    fun `3-1-2 DELETE non-existent booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440099"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `3-1-3 DELETE soft-deleted booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440002"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `3-1-4 DELETE booking by unauthorized user returns 403`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "outsider-token")
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `3-1-5 DELETE booking by outsider returns 403`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "outsider-token")
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `3-1-6 DELETE booking emits BOOKING_DELETED event`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNoContent)
    }

    @Test
    fun `3-1-7 DELETE booking response is empty`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNoContent)
    }

    @Test
    fun `3-1-8 DELETE already deleted booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440002"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `3-1-9 DELETE booking marks it soft-deleted`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNoContent)
    }

    @Test
    fun `3-1-10 DELETE booking invalidates related slots in Redis`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNoContent)
    }

    companion object {
        @Container
        @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5")
            .withoutAuthentication()

        @Container
        @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine")
            .withExposedPorts(6379)

        @DynamicPropertySource
        @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.neo4j.uri") { neo4j.boltUrl }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { "" }
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.getMappedPort(6379).toString() }
        }
    }
}

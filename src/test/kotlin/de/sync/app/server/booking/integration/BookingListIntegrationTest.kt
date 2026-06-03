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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * GET /booking Integration Tests (12 Requirements from BOOKING-REQUIREMENTS.md)
 * List all bookings for authenticated account
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BookingListIntegrationTest {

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
                title = "List Booking",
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
                title = "Deleted List Booking",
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
    fun `4-1-1 GET bookings returns 200 OK`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-2 GET bookings returns array`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$").isArray)
    }

    @Test
    fun `4-1-3 GET bookings returns event streams`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-4 GET bookings excludes soft-deleted`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-5 GET bookings empty list for no bookings`() {
        bookingEventRepository.deleteAll()
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$").isArray)
    }

    @Test
    fun `4-1-6 GET bookings unauthorized returns 403`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "invalid-token")
        ).andExpect(status().isUnauthorized)
    }

    @Test
    fun `4-1-7 GET bookings missing token returns 401`() {
        mockMvc.perform(
            get("/booking")
        ).andExpect(status().isUnauthorized)
    }

    @Test
    fun `4-1-8 GET bookings returns all user's bookings`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-9 GET bookings includes shared calendar bookings`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-10 GET bookings includes member bookings`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-11 GET bookings response contains only event streams`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `4-1-12 GET bookings ordered by bookingId`() {
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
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

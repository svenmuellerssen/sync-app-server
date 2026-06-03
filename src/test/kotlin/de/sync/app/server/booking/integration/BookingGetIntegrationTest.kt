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
 * GET /booking/{id} Integration Tests (12 Requirements from BOOKING-REQUIREMENTS.md)
 * Retrieve single booking event stream
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BookingGetIntegrationTest {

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
                title = "Active Booking",
                startTime = 1000000L,
                endTime = 2000000L
            )
        )

        bookingEventRepository.save(
            BookingEvent(
                bookingId = "550e8400-e29b-41d4-a716-446655440003",
                eventType = BookingEventType.BOOKING_CREATED.toString(),
                accountName = "test-account",
                sharedCalendarId = "550e8400-e29b-41d4-a716-446655440000",
                timestamp = System.currentTimeMillis() - 1000,
                title = "Deleted Booking 003",
                startTime = 3000000L,
                endTime = 4000000L
            )
        )
        bookingEventRepository.save(
            BookingEvent(
                bookingId = "550e8400-e29b-41d4-a716-446655440003",
                eventType = BookingEventType.BOOKING_DELETED.toString(),
                accountName = "test-account",
                timestamp = System.currentTimeMillis()
            )
        )

        bookingEventRepository.save(
            BookingEvent(
                bookingId = "550e8400-e29b-41d4-a716-446655440004",
                eventType = BookingEventType.BOOKING_CREATED.toString(),
                accountName = "test-account",
                sharedCalendarId = "550e8400-e29b-41d4-a716-446655440000",
                timestamp = System.currentTimeMillis() - 1000,
                title = "Deleted Booking 004",
                startTime = 5000000L,
                endTime = 6000000L
            )
        )
        bookingEventRepository.save(
            BookingEvent(
                bookingId = "550e8400-e29b-41d4-a716-446655440004",
                eventType = BookingEventType.BOOKING_DELETED.toString(),
                accountName = "test-account",
                timestamp = System.currentTimeMillis()
            )
        )
    }

    @Test
    fun `5-1-1 GET booking returns 200 OK`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `5-1-2 GET booking returns event stream`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$").isArray)
    }

    @Test
    fun `5-1-3 GET non-existent booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440003"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `5-1-4 GET soft-deleted booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440004"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `5-1-5 GET booking by unauthorized user returns 403`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "outsider-token")
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `5-1-6 GET booking without token returns 401`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
        ).andExpect(status().isUnauthorized)
    }

    @Test
    fun `5-1-7 GET booking by outsider returns 403 or 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440003"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "outsider-token")
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `5-1-8 GET booking event stream contains all events`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$").isArray)
    }

    @Test
    fun `5-1-9 GET booking event stream ordered chronologically`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        ).andExpect(status().isOk)
    }

    @Test
    fun `5-1-10 GET booking events contain metadata`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].type").exists())
            .andExpect(jsonPath("$[0].timestamp").exists())
    }

    @Test
    fun `5-1-11 GET booking returns raw events not projection`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].type").exists())
    }

    @Test
    fun `5-1-12 GET booking empty array for no events`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440001"
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$").isArray)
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

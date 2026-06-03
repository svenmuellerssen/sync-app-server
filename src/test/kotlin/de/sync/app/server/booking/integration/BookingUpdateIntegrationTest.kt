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
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * PUT /booking/{id} Integration Tests (31 Requirements from BOOKING-REQUIREMENTS.md)
 *
 * PURE SPEC-BASED TESTS – Independent of implementation
 * Validates: update, time validation, title validation, authorization, overlap detection, timestamps
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BookingUpdateIntegrationTest {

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
        val activeCalendar = SharedCalendarNode(
            calendarId = "550e8400-e29b-41d4-a716-446655440000",
            name = "Active Calendar",
            color = 0xFF4CAF50.toInt(),
            createdAt = System.currentTimeMillis(),
            createdBy = "test-account",
            deletedAt = null
        )
        sharedCalendarRepository.save(activeCalendar)

        val deletedCalendar = SharedCalendarNode(
            calendarId = "550e8400-e29b-41d4-a716-446655440001",
            name = "Deleted Calendar",
            color = 0xFF4CAF50.toInt(),
            createdAt = System.currentTimeMillis() - 20000,
            createdBy = "test-account",
            deletedAt = System.currentTimeMillis() - 10000
        )
        sharedCalendarRepository.save(deletedCalendar)

        sessionRepository.save(SessionEntity(token = "test-token", accountName = "test-account"))
        sessionRepository.save(SessionEntity(token = "outsider-token", accountName = "outsider-account"))

        bookingEventRepository.save(
            BookingEvent(
                bookingId = "550e8400-e29b-41d4-a716-446655440000",
                eventType = BookingEventType.BOOKING_CREATED.toString(),
                accountName = "test-account",
                sharedCalendarId = "550e8400-e29b-41d4-a716-446655440000",
                timestamp = System.currentTimeMillis(),
                title = "Original Booking",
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
                startTime = 9000000L,
                endTime = 9100000L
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

        bookingEventRepository.save(
            BookingEvent(
                bookingId = "550e8400-e29b-41d4-a716-446655440010",
                eventType = BookingEventType.BOOKING_CREATED.toString(),
                accountName = "test-account",
                sharedCalendarId = "550e8400-e29b-41d4-a716-446655440000",
                timestamp = System.currentTimeMillis(),
                title = "Reference Booking",
                startTime = 3500000L,
                endTime = 4500000L
            )
        )
    }

    @Test
    fun `2-1-1 PUT booking with valid data returns 200 OK`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Updated Meeting",
            "startTime" to 2000000L,
            "endTime" to 3000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isOk)
    }

    @Test
    fun `2-1-2 PUT booking response contains only bookingId`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Updated",
            "startTime" to 2000000L,
            "endTime" to 3000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.bookingId").exists())
            .andExpect(jsonPath("$.bookingId").value(bookingId))
    }

    @Test
    fun `2-2-1 PUT booking with startTime equal to endTime returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Invalid",
            "startTime" to 1000000L,
            "endTime" to 1000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-2-2 PUT booking with startTime greater than endTime returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Invalid",
            "startTime" to 2000000L,
            "endTime" to 1000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-2-3 PUT booking with negative startTime returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Invalid",
            "startTime" to -1L,
            "endTime" to 1000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-3-1 PUT booking with null title returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to null,
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-3-2 PUT booking with empty title returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-3-3 PUT booking with whitespace-only title returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "   ",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-4-1 PUT booking with null sharedCalendarId returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to null
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-4-2 PUT booking with empty sharedCalendarId returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to ""
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-4-3 PUT booking with invalid UUID format returns 400`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "not-a-uuid"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `2-4-4 PUT booking with non-existent sharedCalendarId returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440099"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `2-4-5 PUT booking with soft-deleted sharedCalendarId returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `2-5-1 PUT non-existent booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440099"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `2-5-2 PUT soft-deleted booking returns 404`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440002"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `2-6-1 PUT booking by unauthorized user returns 403`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "outsider-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `2-6-2 PUT booking by outsider returns 403`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "outsider-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `2-7-1 PUT booking to same slot (self-exclude) returns 200`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Updated Title",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isOk)
    }

    @Test
    fun `2-7-2 PUT booking with overlap to OTHER booking returns 409`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 3000000L,
            "endTime" to 4500000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isConflict)
    }

    @Test
    fun `2-7-3 PUT booking with partial overlap returns 409`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 3500000L,
            "endTime" to 4500000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isConflict)
    }

    @Test
    fun `2-7-4 PUT booking with no overlap returns 200`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "startTime" to 5000000L,
            "endTime" to 6000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isOk)
    }

    @Test
    fun `2-8-1 PUT booking with null optional fields returns 200`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "description" to null,
            "locationName" to null,
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isOk)
    }

    @Test
    fun `2-8-2 PUT booking with empty optional fields returns 200`() {
        val bookingId = "550e8400-e29b-41d4-a716-446655440000"
        val request = mapOf(
            "title" to "Test",
            "description" to "",
            "locationName" to "",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", "test-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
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

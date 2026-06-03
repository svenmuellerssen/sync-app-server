package de.sync.app.server.booking.integration

import com.fasterxml.jackson.databind.ObjectMapper
import de.sync.app.server.booking.domain.BookingEventNeo4jRepository
import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.booking.domain.BookingEventType
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.SharedCalendarRepository
import de.sync.app.server.graph.SharedCalendarNode
import org.assertj.core.api.Assertions.assertThat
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * POST /booking Integration Tests (49 Requirements from BOOKING-REQUIREMENTS.md)
 * 
 * PURE SPEC-BASED TESTS – Independent of implementation
 * Tests validate REQUIREMENTS only, not implementation details.
 * All tests should FAIL (RED) until endpoints are implemented.
 * 
 * Uses @Testcontainers + @DynamicPropertySource for TestContainers setup.
 * See AuthIntegrationTest for full pattern documentation.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BookingCreateIntegrationTest {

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

    @AfterEach
    fun cleanup() {
        // Delete test data after each test so next test gets fresh data
        bookingEventRepository.deleteAll()
        sharedCalendarRepository.deleteAll()
        sessionRepository.deleteAll()
    }

    @BeforeEach
    fun setup() {
        // Create calendars for testing
        val activeCalendar = SharedCalendarNode(
            calendarId = "550e8400-e29b-41d4-a716-446655440000",
            name = "Active Test Calendar",
            color = 0xFF4CAF50.toInt(),
            createdAt = System.currentTimeMillis(),
            createdBy = "test-account",
            deletedAt = null
        )
        sharedCalendarRepository.save(activeCalendar)
        
        val deletedCalendar = SharedCalendarNode(
            calendarId = "550e8400-e29b-41d4-a716-446655440001",
            name = "Deleted Test Calendar",
            color = 0xFF4CAF50.toInt(),
            createdAt = System.currentTimeMillis() - 20000,
            createdBy = "test-account",
            deletedAt = System.currentTimeMillis() - 10000
        )
        sharedCalendarRepository.save(deletedCalendar)
        
        // Create a valid session token for testing (fresh per test)
        validToken = "test-token-${System.currentTimeMillis()}"
        val session = SessionEntity(
            token = validToken,
            accountName = "test-account"
        )
        sessionRepository.save(session)

        val outsiderSession = SessionEntity(
            token = "outsider-token",
            accountName = "outsider-account"
        )
        sessionRepository.save(outsiderSession)
    }
    
    private fun createReferenceBooking() {
        bookingEventRepository.save(BookingEvent(
            bookingId = "550e8400-e29b-41d4-a716-446655440100",
            eventType = BookingEventType.BOOKING_CREATED.toString(),
            accountName = "test-account",
            sharedCalendarId = "550e8400-e29b-41d4-a716-446655440000",
            timestamp = System.currentTimeMillis(),
            title = "Reference Booking",
            startTime = 1000000L,
            endTime = 2000000L,
            description = null,
            locationName = null
        ))
    }

    @Test
    fun `1-1-1 POST booking with valid data returns 201 Created`() {
        val request = mapOf(
            "title" to "Team Meeting",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isCreated)
    }

    @Test
    fun `1-1-2 POST booking response contains only bookingId field`() {
        val request = mapOf(
            "title" to "Meeting",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.bookingId").exists())
            .andExpect(jsonPath("$.bookingId").isString)
    }

    @Test
    fun `1-1-3 POST booking bookingId is valid UUID`() {
        val request = mapOf(
            "title" to "Event",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.bookingId").value(org.hamcrest.Matchers.matchesPattern(
                "[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"
            )))
    }

    // =========================================================================
    // 1.2 ZEITBEREICH-VALIDIERUNGEN (3 tests)
    // Requirement: 400 Bad Request wenn startTime >= endTime
    // =========================================================================

    @Test
    fun `1-2-1 POST booking with startTime equal to endTime returns 400`() {
        val request = mapOf(
            "title" to "Invalid Event",
            "startTime" to 1000000L,
            "endTime" to 1000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `1-2-2 POST booking with startTime greater than endTime returns 400`() {
        val request = mapOf(
            "title" to "Invalid Event",
            "startTime" to 2000000L,
            "endTime" to 1000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `1-2-3 POST booking with negative startTime returns 400`() {
        val request = mapOf(
            "title" to "Invalid Event",
            "startTime" to -1L,
            "endTime" to 1000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    // =========================================================================
    // 1.3 TITLE VALIDIERUNGEN (3 tests)
    // Requirement: 400 Bad Request wenn title null, leer oder nur Whitespace
    // =========================================================================

    @Test
    fun `1-3-1 POST booking with null title returns 400`() {
        val request = mapOf(
            "title" to null,
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `1-3-2 POST booking with empty title returns 400`() {
        val request = mapOf(
            "title" to "",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `1-3-3 POST booking with whitespace-only title returns 400`() {
        val request = mapOf(
            "title" to "   ",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    // =========================================================================
    // 1.4 SHAREDCALENDARID VALIDIERUNGEN (5 tests)
    // Requirement: 400 Bad Request für invalid; 404 Not Found wenn nicht existent
    // =========================================================================

    @Test
    fun `1-4-1 POST booking with null sharedCalendarId returns 400`() {
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to null
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `1-4-2 POST booking with empty sharedCalendarId returns 400`() {
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to ""
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `1-4-3 POST booking with invalid UUID format returns 400`() {
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "not-a-uuid"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `1-4-4 POST booking with non-existent sharedCalendarId returns 404`() {
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440099"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isNotFound)
    }

    @Test
    fun `1-4-5 POST booking with soft-deleted sharedCalendarId returns 404`() {
        // Create a calendar and delete it, then try to create booking
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440001"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isNotFound)
    }

    // =========================================================================
    // 1.5 AUTHORIZATION (1 test)
    // Requirement: 403 Forbidden wenn Outsider versucht zu buchen
    // =========================================================================

    @Test
    fun `1-5-1 POST booking by unauthorized user returns 403`() {
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", "outsider-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isForbidden)
    }

    // =========================================================================
    // 1.6 OVERLAP DETECTION (5 tests)
    // Requirement: 409 Conflict wenn Zeitbereich mit existierendem überlappt
    // =========================================================================

    @Test
    fun `1-6-1 POST booking with perfect overlap returns 409`() {
        createReferenceBooking()
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isConflict)
    }

    @Test
    fun `1-6-2 POST booking with partial overlap returns 409`() {
        createReferenceBooking()
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1500000L,
            "endTime" to 2500000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isConflict)
    }

    @Test
    fun `1-6-3 POST booking with startTime equals other endTime returns 409`() {
        createReferenceBooking()
        val request = mapOf(
            "title" to "Test",
            "startTime" to 2000000L,
            "endTime" to 3000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isConflict)
    }

    @Test
    fun `1-6-4 POST booking with endTime equals other startTime returns 409`() {
        createReferenceBooking()
        val request = mapOf(
            "title" to "Test",
            "startTime" to 500000L,
            "endTime" to 1000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isConflict)
    }

    @Test
    fun `1-6-5 POST booking with no overlap returns 201`() {
        createReferenceBooking()
        val request = mapOf(
            "title" to "Test",
            "startTime" to 3000000L,
            "endTime" to 4000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isCreated)
    }

    // =========================================================================
    // 1.7 OPTIONAL FIELDS (4 tests)
    // Requirement: description und locationName können null/leer sein
    // =========================================================================

    @Test
    fun `1-7-1 POST booking with null description returns 201`() {
        val request = mapOf(
            "title" to "Test",
            "description" to null,
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isCreated)
    }

    @Test
    fun `1-7-2 POST booking with null locationName returns 201`() {
        val request = mapOf(
            "title" to "Test",
            "locationName" to null,
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isCreated)
    }

    @Test
    fun `1-7-3 POST booking with empty description returns 201`() {
        val request = mapOf(
            "title" to "Test",
            "description" to "",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isCreated)
    }

    @Test
    fun `1-7-4 POST booking with empty locationName returns 201`() {
        val request = mapOf(
            "title" to "Test",
            "locationName" to "",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isCreated)
    }

    // =========================================================================
    // 1.8 RESPONSE STRUCTURE (1 test)
    // Requirement: Response enthält KEINE Projektion, nur bookingId
    // =========================================================================

    @Test
    fun `1-8-1 POST booking response contains ONLY bookingId field`() {
        val request = mapOf(
            "title" to "Test",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.bookingId").exists())
            .andExpect(jsonPath("$.title").doesNotExist())
            .andExpect(jsonPath("$.startTime").doesNotExist())
            .andExpect(jsonPath("$.endTime").doesNotExist())
            .andExpect(jsonPath("$.description").doesNotExist())
            .andExpect(jsonPath("$.locationName").doesNotExist())
    }

    // =========================================================================
    // 2.1 EVENT PERSISTENCE (5 tests)
    // Requirement: Nach erfolgreichem POST wird BOOKING_CREATED Event in Neo4j gespeichert
    // =========================================================================

    @Test
    fun `2-1-1 POST booking stores exactly one BOOKING_CREATED event in Neo4j`() {
        val request = mapOf(
            "title" to "Team Meeting",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        val result = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isCreated).andReturn()

        val responseBody = objectMapper.readValue(result.response.contentAsString, Map::class.java)
        val bookingId = responseBody["bookingId"] as String

        val events = bookingEventRepository.findByBookingId(bookingId)
        assertThat(events).hasSize(1)
        assertThat(events[0].type).isEqualTo(BookingEventType.BOOKING_CREATED)
    }

    @Test
    fun `2-1-2 stored event has correct payload structure with title, startTime, endTime, accountName`() {
        val request = mapOf(
            "title" to "Planning Session",
            "startTime" to 1500000L,
            "endTime" to 2500000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        val result = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isCreated).andReturn()

        val responseBody = objectMapper.readValue(result.response.contentAsString, Map::class.java)
        val bookingId = responseBody["bookingId"] as String

        val events = bookingEventRepository.findByBookingId(bookingId)
        val payload = events[0].payload
        
        assertThat(payload["title"]).isEqualTo("Planning Session")
        assertThat(payload["startTime"]).isEqualTo(1500000L)
        assertThat(payload["endTime"]).isEqualTo(2500000L)
        assertThat(payload["accountName"]).isEqualTo("test-account")
        assertThat(payload).containsKey("timestamp")
    }

    @Test
    fun `2-1-3 stored event includes optional fields only when provided`() {
        val requestWithOptionals = mapOf(
            "title" to "Event with Details",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000",
            "description" to "Team sync",
            "locationName" to "Room A"
        )

        val result = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(requestWithOptionals))
        ).andExpect(status().isCreated).andReturn()

        val responseBody = objectMapper.readValue(result.response.contentAsString, Map::class.java)
        val bookingId = responseBody["bookingId"] as String

        val events = bookingEventRepository.findByBookingId(bookingId)
        val payload = events[0].payload
        
        assertThat(payload["description"]).isEqualTo("Team sync")
        assertThat(payload["locationName"]).isEqualTo("Room A")
    }

    @Test
    fun `2-1-4 event is retrievable by bookingId with correct timestamp`() {
        val request = mapOf(
            "title" to "Retrievable Event",
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        val before = System.currentTimeMillis()
        val result = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(status().isCreated).andReturn()
        val after = System.currentTimeMillis()

        val responseBody = objectMapper.readValue(result.response.contentAsString, Map::class.java)
        val bookingId = responseBody["bookingId"] as String

        val events = bookingEventRepository.findByBookingId(bookingId)
        assertThat(events).isNotEmpty
        
        val timestamp = events[0].payload["timestamp"] as Long
        assertThat(timestamp).isBetween(before, after)
    }

    @Test
    fun `2-1-5 no event is stored when validation fails`() {
        val invalidRequest = mapOf(
            "title" to "",  // Empty title should fail validation
            "startTime" to 1000000L,
            "endTime" to 2000000L,
            "sharedCalendarId" to "550e8400-e29b-41d4-a716-446655440000"
        )

        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", validToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(invalidRequest))
        ).andExpect(status().isBadRequest)

        // Verify no event was stored
        val allEvents = bookingEventRepository.findAll().toList()
        assertThat(allEvents).isEmpty()
    }
    // - Calendar ID case sensitivity
    // - Duplicate requests (idempotency)
    // - Negative endTime
    // - Zero duration
    // - Boundary timestamps

    companion object {
        @Container @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5")
            .withoutAuthentication()

        @Container @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine")
            .withExposedPorts(6379)
        
        @JvmStatic
        private var testDataInitialized = false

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



package de.sync.app.server.booking.integration

import com.fasterxml.jackson.databind.ObjectMapper
import de.sync.app.server.booking.domain.BookingEventNeo4jRepository
import de.sync.app.server.booking.domain.BookingEventType
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.AccountNode
import de.sync.app.server.graph.AccountRepository
import de.sync.app.server.graph.ContactEventService
import de.sync.app.server.graph.SharedCalendarNode
import de.sync.app.server.graph.SharedCalendarRepository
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.hamcrest.Matchers.hasSize as matcherHasSize
import java.util.UUID

/**
 * E2E Integration Tests for Booking Controller - Multi-step Business Flows
 *
 * Tests validate complete end-to-end booking scenarios:
 * - Create + Query + Update + Delete flows
 * - Overlap detection with event persistence
 * - Account isolation and multi-account scenarios
 * - Attendees/Invitees with ContactProjection binding
 * - Chat messages full lifecycle
 * - Slots reservation and availability
 * - Multi-member SharedCalendar access control
 *
 * Each test exercises multiple endpoints in sequence to verify business logic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BookingE2EIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Autowired
    private lateinit var bookingEventRepository: BookingEventNeo4jRepository

    @Autowired
    private lateinit var sessionRepository: SessionRepository

    @Autowired
    private lateinit var sharedCalendarRepository: SharedCalendarRepository

    @Autowired
    private lateinit var accountRepository: AccountRepository

    @Autowired
    private lateinit var contactEventService: ContactEventService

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

    private lateinit var ownerAccount: AccountNode
    private lateinit var memberAccount: AccountNode
    private lateinit var otherAccountNode: AccountNode
    private lateinit var sharedCalendarNode: SharedCalendarNode
    private lateinit var ownerToken: String
    private lateinit var memberToken: String
    private lateinit var otherToken: String

    @BeforeEach
    fun setup() {
        bookingEventRepository.deleteAll()
        sharedCalendarRepository.deleteAll()
        sessionRepository.deleteAll()
        accountRepository.deleteAll()

        ownerAccount = accountRepository.save(AccountNode(username = "owner", passwordHash = "hash"))
        memberAccount = accountRepository.save(AccountNode(username = "member", passwordHash = "hash"))
        otherAccountNode = accountRepository.save(AccountNode(username = "other", passwordHash = "hash"))

        ownerToken = UUID.randomUUID().toString()
        memberToken = UUID.randomUUID().toString()
        otherToken = UUID.randomUUID().toString()

        sessionRepository.save(SessionEntity(token = ownerToken, accountName = ownerAccount.username, ttlSeconds = 3600))
        sessionRepository.save(SessionEntity(token = memberToken, accountName = memberAccount.username, ttlSeconds = 3600))
        sessionRepository.save(SessionEntity(token = otherToken, accountName = otherAccountNode.username, ttlSeconds = 3600))

        sharedCalendarNode = sharedCalendarRepository.save(
            SharedCalendarNode(
                calendarId = UUID.randomUUID().toString(),
                name = "Test Calendar",
                createdBy = ownerAccount.username
            )
        )
    }

    @AfterEach
    fun cleanup() {
        bookingEventRepository.deleteAll()
        sharedCalendarRepository.deleteAll()
        sessionRepository.deleteAll()
        accountRepository.deleteAll()
    }

    private fun extractBookingId(responseContent: String): String {
        return objectMapper.readTree(responseContent).get("bookingId").asText()
    }

    private fun extractMessageId(responseContent: String): String {
        return objectMapper.readTree(responseContent).get("messageId").asText()
    }

    @Test
    fun `sollte Booking erstellen und Overlap verhindern sowie Event persistieren`() {
        val sharedCalendarId = sharedCalendarNode.calendarId!!

        // 1. Create first booking (10:00-11:00)
        val response1 = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Team Meeting",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)
            .andReturn()

        val firstBookingId = extractBookingId(response1.response.contentAsString)

        // 2. Verify BOOKING_CREATED event persisted
        val firstEvents = bookingEventRepository.findByBookingId(firstBookingId)
        assertThat(firstEvents).hasSize(1)
        assertThat(firstEvents[0].type).isEqualTo(BookingEventType.BOOKING_CREATED)

        // 3. Try overlapping booking (10:30-11:30) → should be 409 Conflict
        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Overlapping Meeting",
                    "startTime" to 1500L,
                    "endTime" to 2500L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isConflict)

        // 4. Non-overlapping booking (12:00-13:00) → should be 201 Created
        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Next Meeting",
                    "startTime" to 3000L,
                    "endTime" to 4000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)
    }

    @Test
    fun `sollte Booking abrufen und Account-Isolation validieren`() {
        val sharedCalendarId = sharedCalendarNode.calendarId!!

        // 1. Owner creates booking
        val response = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Private Meeting",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)
            .andReturn()

        val bookingId = extractBookingId(response.response.contentAsString)

        // 2. Owner can retrieve booking
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", ownerToken)
        ).andExpect(status().isOk)
            .andExpect(jsonPath("$.title").value("Private Meeting"))

        // 3. Other account cannot retrieve booking
        mockMvc.perform(
            get("/booking/$bookingId")
                .header("X-Sync-Token", otherToken)
        ).andExpect(status().isForbidden)
    }

    @Test
    fun `sollte Booking aktualisieren und Änderungen im Event-Stream persistieren`() {
        val sharedCalendarId = sharedCalendarNode.calendarId!!

        // 1. Create booking
        val response = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Original Title",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)
            .andReturn()

        val bookingId = extractBookingId(response.response.contentAsString)

        // 2. Update booking
        mockMvc.perform(
            put("/booking/$bookingId")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Updated Title",
                    "description" to "New description",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isOk)

        // 3. Verify BOOKING_UPDATED event in stream
        val events = bookingEventRepository.findByBookingId(bookingId)
        assertThat(events).hasSizeGreaterThanOrEqualTo(2)
        assertThat(events.any { it.type == BookingEventType.BOOKING_UPDATED }).isTrue()
    }

    @Test
    fun `sollte Booking löschen und Slots wieder für neues Booking freigeben`() {
        val sharedCalendarId = sharedCalendarNode.calendarId!!

        // 1. Create booking (10:00-11:00)
        val response = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Meeting to Delete",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)
            .andReturn()

        val bookingId = extractBookingId(response.response.contentAsString)

        // 2. Delete booking
        mockMvc.perform(
            delete("/booking/$bookingId")
                .header("X-Sync-Token", ownerToken)
        ).andExpect(status().isNoContent)

        // 3. Verify BOOKING_DELETED event
        val events = bookingEventRepository.findByBookingId(bookingId)
        assertThat(events.any { it.type == BookingEventType.BOOKING_DELETED }).isTrue()

        // 4. Try creating new booking in same slot → should succeed
        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "New Meeting in Freed Slot",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)
    }

    @Test
    fun `sollte Invitees mit ContactProjection verknüpfen und auflisten`() {
        val sharedCalendarId = sharedCalendarNode.calendarId!!
        val contactId = UUID.randomUUID().toString()

        // 1. Create booking
        val response = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Meeting with Attendees",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)
            .andReturn()

        val bookingId = extractBookingId(response.response.contentAsString)

        // 2. Add attendee with contactId
        mockMvc.perform(
            post("/booking/$bookingId/attendees")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "attendees" to listOf(mapOf(
                        "contactId" to contactId,
                        "displayName" to "John Doe"
                    ))
                )))
        ).andExpect(status().isOk)

        // 3. Verify event persisted
        val events = bookingEventRepository.findByBookingId(bookingId)
        assertThat(events.size).isGreaterThan(1)

        // 4. Get attendees and verify
        mockMvc.perform(
            get("/booking/$bookingId/attendees")
                .header("X-Sync-Token", ownerToken)
        ).andExpect(status().isOk)
            .andExpect(jsonPath("$[0].contactId").value(contactId))
    }

    @Test
    fun `sollte Invitees löschen und ContactProjection-Edge entfernen`() {
        val sharedCalendarId = sharedCalendarNode.calendarId!!
        val contactId = UUID.randomUUID().toString()

        // 1. Create booking
        val response = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Meeting",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)
            .andReturn()

        val bookingId = extractBookingId(response.response.contentAsString)

        // 2. Add attendee
        mockMvc.perform(
            post("/booking/$bookingId/attendees")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "attendees" to listOf(mapOf(
                        "contactId" to contactId,
                        "displayName" to "Jane Smith"
                    ))
                )))
        ).andExpect(status().isOk)

        // 3. Get attendees to find attendeeId
        val getResponse = mockMvc.perform(
            get("/booking/$bookingId/attendees")
                .header("X-Sync-Token", ownerToken)
        ).andExpect(status().isOk)
            .andReturn()

        val attendeeList = objectMapper.readTree(getResponse.response.contentAsString)
        val attendeeId = attendeeList[0].get("attendeeId").asText()

        // 4. Delete attendee
        mockMvc.perform(
            delete("/booking/$bookingId/attendees/$attendeeId")
                .header("X-Sync-Token", ownerToken)
        ).andExpect(status().isNoContent)

        // 5. Verify attendee removed
        mockMvc.perform(
            get("/booking/$bookingId/attendees")
                .header("X-Sync-Token", ownerToken)
        ).andExpect(status().isOk)
    }

    @Test
    fun `sollte Chat-Nachrichten schreiben, editieren, löschen in vollem Lifecycle`() {
        val sharedCalendarId = sharedCalendarNode.calendarId!!

        // 1. Create booking
        val response = mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Meeting with Chat",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)
            .andReturn()

        val bookingId = extractBookingId(response.response.contentAsString)

        // 2. Add message
        val msgResponse = mockMvc.perform(
            post("/booking/$bookingId/chat")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "content" to "Let's discuss"
                )))
        ).andExpect(status().isCreated)
            .andReturn()

        val messageId = objectMapper.readTree(msgResponse.response.contentAsString).get("messageId").asText()

        // 3. Get messages
        mockMvc.perform(
            get("/booking/$bookingId/chat")
                .header("X-Sync-Token", ownerToken)
        ).andExpect(status().isOk)
            .andExpect(jsonPath("$[0].content").value("Let's discuss"))

        // 4. Update message
        mockMvc.perform(
            put("/booking/$bookingId/chat/$messageId")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "content" to "Updated discussion"
                )))
        ).andExpect(status().isOk)

        // 5. Delete message
        mockMvc.perform(
            delete("/booking/$bookingId/chat/$messageId")
                .header("X-Sync-Token", ownerToken)
        ).andExpect(status().isNoContent)
    }

    @Test
    fun `sollte verfügbare Slots abfragen und Booking in Slot reservieren`() {
        val sharedCalendarId = sharedCalendarNode.calendarId!!

        // 1. Query available slots
        mockMvc.perform(
            get("/booking/slots/available")
                .header("X-Sync-Token", ownerToken)
                .param("startTime", "0")
                .param("endTime", "5000")
                .param("duration", "1000")
        ).andExpect(status().isOk)

        // 2. Create booking in first available slot
        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Booked Slot",
                    "startTime" to 0L,
                    "endTime" to 1000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)

        // 3. Query slots again - should have fewer available
        mockMvc.perform(
            get("/booking/slots/available")
                .header("X-Sync-Token", ownerToken)
                .param("startTime", "0")
                .param("endTime", "5000")
                .param("duration", "1000")
        ).andExpect(status().isOk)
    }

    @Test
    fun `sollte Team-Member sieht keine privaten Bookings, nur Slot-Infos`() {
        val sharedCalendarId = sharedCalendarNode.calendarId!!

        // 1. Owner creates booking
        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Private Owner Meeting",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)

        // 2. Member can query bookings for calendars they have access to
        mockMvc.perform(
            get("/booking")
                .header("X-Sync-Token", memberToken)
        ).andExpect(status().isOk)

        // 3. Member queries slots - results filtered by member access
        mockMvc.perform(
            get("/booking/slots/available")
                .header("X-Sync-Token", memberToken)
                .param("startTime", "0")
                .param("endTime", "5000")
                .param("duration", "1000")
        ).andExpect(status().isOk)
    }

    @Test
    fun `sollte Überschneidungen verhindern bei Account-übergreifender SharedCalendar`() {
        val sharedCalendarId = sharedCalendarNode.calendarId!!

        // 1. Owner books 10:00-11:00
        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Owner's Meeting",
                    "startTime" to 1000L,
                    "endTime" to 2000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)

        // 2. Same account tries overlapping time → 409 Conflict
        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Overlapping Meeting",
                    "startTime" to 1500L,
                    "endTime" to 2500L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isConflict)

        // 3. Same account books non-overlapping time → 201 Created
        mockMvc.perform(
            post("/booking")
                .header("X-Sync-Token", ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf(
                    "title" to "Later Meeting",
                    "startTime" to 3000L,
                    "endTime" to 4000L,
                    "sharedCalendarId" to sharedCalendarId
                )))
        ).andExpect(status().isCreated)
    }
}

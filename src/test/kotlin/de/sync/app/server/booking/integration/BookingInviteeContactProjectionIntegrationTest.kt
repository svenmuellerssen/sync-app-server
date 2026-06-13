package de.sync.app.server.booking.integration

import com.fasterxml.jackson.databind.ObjectMapper
import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.booking.domain.BookingEventNeo4jRepository
import de.sync.app.server.booking.domain.BookingEventType
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.ContactEventService
import de.sync.app.server.graph.AccountNode
import de.sync.app.server.graph.AccountRepository
import de.sync.app.server.graph.ContactCreatedEvent
import de.sync.app.server.graph.ContactEventNode
import de.sync.app.server.graph.ContactEventRepository
import de.sync.app.server.graph.ContactEventStreamNode
import de.sync.app.server.graph.ContactEventStreamRepository
import de.sync.app.server.graph.ContactProjectionRepository
import de.sync.app.server.graph.SharedCalendarNode
import de.sync.app.server.graph.SharedCalendarRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.neo4j.driver.Driver
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("MIG-1: Booking Attendee ContactProjection Resolution - displayName from Client + ContactId Resolution")
class BookingInviteeContactProjectionIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var bookingEventRepository: BookingEventNeo4jRepository
    @Autowired private lateinit var sessionRepository: SessionRepository
    @Autowired private lateinit var sharedCalendarRepository: SharedCalendarRepository
    @Autowired private lateinit var accountRepository: AccountRepository
    @Autowired private lateinit var contactEventStreamRepository: ContactEventStreamRepository
    @Autowired private lateinit var contactEventRepository: ContactEventRepository
    @Autowired private lateinit var contactProjectionRepository: ContactProjectionRepository
    @Autowired private lateinit var contactEventService: ContactEventService
    @Autowired private lateinit var driver: Driver
    @Autowired private lateinit var objectMapper: ObjectMapper

    companion object {
        private const val BOOKING_ID = "booking-456"
        private const val CALENDAR_ID = "calendar-789"
        private const val ACCOUNT_NAME = "test@example.com"
        private const val TOKEN = "test-token"
        private const val CONTACT_ID_WITH_PROJECTION = "contact-with-proj"
        private const val CONTACT_ID_WITHOUT_PROJECTION = "contact-no-proj"
        private const val CLIENT_PROVIDED_DISPLAY_NAME = "Alice from Client"
        private const val CONTACT_DISPLAY_NAME_IN_DB = "Alice in Database"

        @Container @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5").withoutAuthentication()

        @Container @JvmStatic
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

    @BeforeEach
    fun setup() {
        bookingEventRepository.deleteAll()
        sharedCalendarRepository.deleteAll()
        sessionRepository.deleteAll()
        accountRepository.deleteAll()
        contactEventRepository.deleteAll()
        contactEventStreamRepository.deleteAll()

        // Setup: Account and calendar
        val account = accountRepository.save(AccountNode(username = ACCOUNT_NAME, passwordHash = "hash"))
        sharedCalendarRepository.save(SharedCalendarNode(
            calendarId = CALENDAR_ID,
            name = "Test Calendar",
            createdBy = ACCOUNT_NAME,
            owner = account
        ))
        sessionRepository.save(SessionEntity(token = TOKEN, accountName = ACCOUNT_NAME))

        // Setup: Initial booking
        bookingEventRepository.save(BookingEvent(
            bookingId = BOOKING_ID,
            eventType = BookingEventType.BOOKING_CREATED.toString(),
            accountName = ACCOUNT_NAME,
            sharedCalendarId = CALENDAR_ID,
            title = "Test Booking",
            startTime = 1000L,
            endTime = 2000L,
            timestamp = System.currentTimeMillis()
        ))

        // Setup: ContactProjection with CONTACT_CREATED event (for resolving relationship only)
        val now = System.currentTimeMillis()
        var contactStream = ContactEventStreamNode(
            accountName = ACCOUNT_NAME,
            syncId = CONTACT_ID_WITH_PROJECTION,
            lookupKey = "lookup-" + CONTACT_ID_WITH_PROJECTION,
            createdAt = now,
            lastEventAt = now
        )
        contactStream = contactEventStreamRepository.save(contactStream)

        val contactCreatedEvent = ContactCreatedEvent(
            syncId = CONTACT_ID_WITH_PROJECTION,
            accountName = ACCOUNT_NAME,
            timestamp = now,
            versionId = "v1",
            lookupKey = "lookup-" + CONTACT_ID_WITH_PROJECTION,
            displayName = CONTACT_DISPLAY_NAME_IN_DB,
            givenName = "Alice",
            familyName = "Database"
        )

        val eventNode = ContactEventNode(
            eventType = "CONTACT_CREATED",
            payload = objectMapper.writeValueAsString(contactCreatedEvent),
            timestamp = now,
            sequenceNumber = 0,
            eventVersionId = "v1"
        )

        val savedEvent = contactEventRepository.save(eventNode)
        contactEventStreamRepository.linkEvents(contactStream.id!!, listOfNotNull(savedEvent.id))
    }

    @AfterEach
    fun cleanup() {
        bookingEventRepository.deleteAll()
        sharedCalendarRepository.deleteAll()
        sessionRepository.deleteAll()
        accountRepository.deleteAll()
        contactEventRepository.deleteAll()
        contactEventStreamRepository.deleteAll()
    }

    @Test
    @DisplayName("shouldUseClientDisplayNameWhenContactIdHasProjection")
    fun shouldUseClientDisplayNameWhenContactIdHasProjection() {
        // Act: Add invitee with CLIENT-provided displayName + contactId that HAS a projection
        mockMvc.perform(
            post("/booking/$BOOKING_ID/attendees")
                .header("X-Sync-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"attendees":[{"contactId":"$CONTACT_ID_WITH_PROJECTION","displayName":"$CLIENT_PROVIDED_DISPLAY_NAME"}]}""")
        )
            .andExpect(status().isOk)

        // Assert: ATTENDEE_CREATED event uses CLIENT displayName (NOT from ContactProjection)
        val events = bookingEventRepository.findAll().filter {
            it.eventType == BookingEventType.ATTENDEE_CREATED.toString() &&
            it.contactId == CONTACT_ID_WITH_PROJECTION
        }
        assertEquals(1, events.size)
        assertEquals(CLIENT_PROVIDED_DISPLAY_NAME, events[0].displayName)
    }

    @Test
    @DisplayName("shouldUseClientDisplayNameWhenContactIdHasNoProjection")
    fun shouldUseClientDisplayNameWhenContactIdHasNoProjection() {
        // Verify no ContactProjection exists for this contact
        val projection = contactProjectionRepository.findByAccountNameAndLookupKey(ACCOUNT_NAME, CONTACT_ID_WITHOUT_PROJECTION)
        assertEquals(null, projection)

        // Act: Add invitee with CLIENT-provided displayName + contactId that has NO projection
        mockMvc.perform(
            post("/booking/$BOOKING_ID/attendees")
                .header("X-Sync-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"attendees":[{"contactId":"$CONTACT_ID_WITHOUT_PROJECTION","displayName":"$CLIENT_PROVIDED_DISPLAY_NAME"}]}""")
        )
            .andExpect(status().isOk)

        // Assert: ATTENDEE_CREATED event uses CLIENT displayName (no projection available, but that's OK)
        val events = bookingEventRepository.findAll().filter {
            it.eventType == BookingEventType.ATTENDEE_CREATED.toString() &&
            it.contactId == CONTACT_ID_WITHOUT_PROJECTION
        }
        assertEquals(1, events.size)
        assertEquals(CLIENT_PROVIDED_DISPLAY_NAME, events[0].displayName)
    }

    @Test
    @DisplayName("shouldCreateContactIdLinkEvenWhenNoProjectionExists")
    fun shouldCreateContactIdLinkEvenWhenNoProjectionExists() {
        // Act: Add invitee with contactId that has NO projection (but contact was in client)
        mockMvc.perform(
            post("/booking/$BOOKING_ID/attendees")
                .header("X-Sync-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"attendees":[{"contactId":"$CONTACT_ID_WITHOUT_PROJECTION","displayName":"External Contact"}]}""")
        )
            .andExpect(status().isOk)

        // Assert: Attendee event was created with contactId preserved (for later resolution if contact is synced)
        val events = bookingEventRepository.findAll().filter {
            it.eventType == BookingEventType.ATTENDEE_CREATED.toString()
        }
        assertEquals(1, events.size)
        assertEquals(CONTACT_ID_WITHOUT_PROJECTION, events[0].contactId)
        assertEquals("External Contact", events[0].displayName)
    }

    @Test
    @DisplayName("shouldFilterDuplicateContactIds")
    fun shouldFilterDuplicateContactIds() {
        // Act: Add two invitees with same contactId
        mockMvc.perform(
            post("/booking/$BOOKING_ID/attendees")
                .header("X-Sync-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"attendees":[{"contactId":"$CONTACT_ID_WITH_PROJECTION","displayName":"Alice"},{"contactId":"$CONTACT_ID_WITH_PROJECTION","displayName":"Alice"}]}""")
        )
            .andExpect(status().isOk)

        // Assert: Only one invitee event was created (duplicate filtered)
        val events = bookingEventRepository.findAll().filter {
            it.eventType == BookingEventType.ATTENDEE_CREATED.toString() &&
            it.contactId == CONTACT_ID_WITH_PROJECTION
        }
        assertEquals(1, events.size)
    }

    @Test
    @DisplayName("REQ-1 should link invitees with lookupKey to ContactProjection")
    fun shouldLinkInviteeToContactProjectionWhenLookupKeyMatches() {
        val lookupKey = "req1-booking-lk"
        contactEventService.upsertContact(
            dto = de.sync.app.server.ContactDtoRequest(
                syncId = "req1-booking-contact",
                lookupKey = lookupKey,
                lastUpdatedAt = System.currentTimeMillis(),
                displayName = "Req1 Booking Contact",
                emailAddresses = emptyList(),
                phoneNumbers = emptyList(),
                postalAddresses = emptyList(),
                instantMessengers = emptyList(),
                organization = null,
            ),
            accountName = ACCOUNT_NAME,
        )

        mockMvc.perform(
            post("/booking/$BOOKING_ID/attendees")
                .header("X-Sync-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"attendees":[{"contactId":"$lookupKey","displayName":"Req1 Booking Contact"}]}""")
        )
            .andExpect(status().isOk)

        val linkedCount = driver.session().use { session ->
            session.run(
                """
                MATCH (:BookingEvent {bookingId: ${'$'}bookingId, eventType: 'ATTENDEE_CREATED', contactId: ${'$'}lookupKey})-[:HAS_CONTACT_PROJECTION]->(c:ContactProjection {accountName: ${'$'}accountName, lookupKey: ${'$'}lookupKey})
                RETURN count(c) AS cnt
                """.trimIndent(),
                mapOf(
                    "bookingId" to BOOKING_ID,
                    "lookupKey" to lookupKey,
                    "accountName" to ACCOUNT_NAME,
                ),
            ).single()["cnt"].asLong()
        }

        assertEquals(1L, linkedCount)
    }
}

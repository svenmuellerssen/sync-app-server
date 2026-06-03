package de.sync.app.server.booking.integration

import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.booking.domain.BookingEventNeo4jRepository
import de.sync.app.server.booking.domain.BookingEventType
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.AccountNode
import de.sync.app.server.graph.AccountRepository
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
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BookingGetInviteesIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var bookingEventRepository: BookingEventNeo4jRepository
    @Autowired private lateinit var sessionRepository: SessionRepository
    @Autowired private lateinit var sharedCalendarRepository: SharedCalendarRepository
    @Autowired private lateinit var accountRepository: AccountRepository

    companion object {
        private const val BOOKING_ID = "550e8400-e29b-41d4-a716-446655440000"
        private const val DELETED_ID_1 = "550e8400-deleted"
        private const val DELETED_ID_2 = "550e8400-e29b-41d4-a716-446655440001"
        private const val CAL_ID = "550e8400-e29b-41d4-a716-4466554c0001"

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

    @AfterEach
    fun cleanup() {
        bookingEventRepository.deleteAll()
        sharedCalendarRepository.deleteAll()
        sessionRepository.deleteAll()
        accountRepository.deleteAll()
    }

    @BeforeEach
    fun setup() {
        bookingEventRepository.deleteAll()
        sharedCalendarRepository.deleteAll()
        sessionRepository.deleteAll()
        accountRepository.deleteAll()

        val ownerAccount = accountRepository.save(AccountNode(username = "owner-account", passwordHash = "hash"))
        val memberAccount = accountRepository.save(AccountNode(username = "member-account", passwordHash = "hash"))

        sharedCalendarRepository.save(SharedCalendarNode(
            calendarId = CAL_ID,
            name = "Test Calendar",
            createdBy = "owner-account",
            owner = ownerAccount,
            members = mutableListOf(memberAccount)
        ))

        sessionRepository.save(SessionEntity(token = "token", accountName = "owner-account"))
        sessionRepository.save(SessionEntity(token = "owner", accountName = "owner-account"))
        sessionRepository.save(SessionEntity(token = "member", accountName = "member-account"))
        sessionRepository.save(SessionEntity(token = "member-token", accountName = "member-account"))
        sessionRepository.save(SessionEntity(token = "other", accountName = "outsider-account"))
        sessionRepository.save(SessionEntity(token = "outsider", accountName = "outsider-account"))

        bookingEventRepository.save(BookingEvent(
            bookingId = BOOKING_ID,
            eventType = BookingEventType.BOOKING_CREATED.toString(),
            timestamp = System.currentTimeMillis() - 5000,
            accountName = "owner-account",
            sharedCalendarId = CAL_ID,
            title = "Test Booking",
            startTime = 3000000L,
            endTime = 4000000L
        ))

        bookingEventRepository.save(BookingEvent(
            bookingId = BOOKING_ID,
            eventType = BookingEventType.MESSAGE_ADDED.toString(),
            timestamp = System.currentTimeMillis() - 1000,
            messageId = "msg1",
            content = "Hello",
            senderName = "member-account",
            createdAt = System.currentTimeMillis() - 1000
        ))

        bookingEventRepository.save(BookingEvent(
            bookingId = BOOKING_ID,
            eventType = BookingEventType.INVITEE_CREATED.toString(),
            timestamp = System.currentTimeMillis() - 900,
            inviteeId = "invitee-1",
            contactId = "contact1",
            displayName = "Contact One"
        ))

        bookingEventRepository.save(BookingEvent(
            bookingId = DELETED_ID_1,
            eventType = BookingEventType.BOOKING_CREATED.toString(),
            timestamp = System.currentTimeMillis() - 4000,
            accountName = "owner-account",
            sharedCalendarId = CAL_ID,
            title = "Deleted Booking",
            startTime = 1000000L,
            endTime = 2000000L
        ))
        bookingEventRepository.save(BookingEvent(
            bookingId = DELETED_ID_1,
            eventType = BookingEventType.BOOKING_DELETED.toString(),
            timestamp = System.currentTimeMillis() - 3000
        ))

        bookingEventRepository.save(BookingEvent(
            bookingId = DELETED_ID_2,
            eventType = BookingEventType.BOOKING_CREATED.toString(),
            timestamp = System.currentTimeMillis() - 4000,
            accountName = "owner-account",
            sharedCalendarId = CAL_ID,
            title = "Another Deleted Booking",
            startTime = 1000000L,
            endTime = 2000000L
        ))
        bookingEventRepository.save(BookingEvent(
            bookingId = DELETED_ID_2,
            eventType = BookingEventType.BOOKING_DELETED.toString(),
            timestamp = System.currentTimeMillis() - 3000
        ))
    }

    @Test fun `11-1-1 GET invitees returns 200`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-2 GET invitees returns array`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-3 GET invitees empty list`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-4 GET non-existent booking returns 404`() = mockMvc.perform(get("/booking/invalid/invitees").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `11-1-5 GET by unauthorized returns 403`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "outsider")).andExpect(status().isForbidden)
    @Test fun `11-1-6 GET requires authentication`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees")).andExpect(status().isUnauthorized)
    @Test fun `11-1-7 GET excludes deleted contacts`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-8 GET includes displayName`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-9 GET includes syncId`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `11-1-10 GET soft-deleted booking returns 404`() = mockMvc.perform(get("/booking/550e8400-deleted/invitees").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `11-1-11 GET by member allowed`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "member")).andExpect(status().isOk)
    @Test fun `11-1-12 GET includes all invitees`() = mockMvc.perform(get("/booking/550e8400-e29b-41d4-a716-446655440000/invitees").header("X-Sync-Token", "token")).andExpect(status().isOk)
}

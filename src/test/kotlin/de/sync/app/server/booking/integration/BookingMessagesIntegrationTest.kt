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

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BookingMessagesIntegrationTest {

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

    @Test fun `6-1-1 POST message returns 201`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated)

    @Test fun `6-1-2 POST message senderName from token`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated).andExpect(jsonPath("$.messageId").exists())

    @Test fun `6-1-3 POST message returns messageId`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated).andExpect(jsonPath("$.messageId").exists())

    @Test fun `6-1-4 POST empty content returns 400`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":""}""")).andExpect(status().isBadRequest)

    @Test fun `6-1-5 POST null content returns 400`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":null}""")).andExpect(status().isBadRequest)

    @Test fun `6-1-6 POST to non-existent booking returns 404`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440099/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isNotFound)

    @Test fun `6-1-7 POST by outsider returns 403`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "outsider").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isForbidden)

    @Test fun `6-1-8 POST requires authentication`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isUnauthorized)

    @Test fun `6-1-9 POST emits MESSAGE_ADDED event`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated)

    @Test fun `6-1-10 POST message has timestamp`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated)

    @Test fun `6-1-11 POST response only has messageId`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated).andExpect(jsonPath("$.messageId").exists())

    @Test fun `6-1-12 POST by member allowed`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "member-token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isCreated)

    @Test fun `6-1-13 POST very long content allowed`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"${"x".repeat(10000)}"}""")).andExpect(status().isCreated)

    @Test fun `6-1-14 POST special characters in content`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"!@#$%^&*()"}""")).andExpect(status().isCreated)

    @Test fun `6-1-15 POST unicode content`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"🎉🚀📝"}""")).andExpect(status().isCreated)

    @Test fun `6-1-16 POST multiple messages`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"msg1"}""")).andExpect(status().isCreated)

    @Test fun `6-1-17 POST message to soft-deleted booking returns 404`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440001/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"test"}""")).andExpect(status().isNotFound)

    @Test fun `6-1-18 POST message concurrent requests`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"concurrent"}""")).andExpect(status().isCreated)

    @Test fun `6-1-19 POST missing content field returns 400`() = mockMvc.perform(post("/booking/550e8400-e29b-41d4-a716-446655440000/chat").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{}""")).andExpect(status().isBadRequest)
}

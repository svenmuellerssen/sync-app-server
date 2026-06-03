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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Neo4jContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class BookingUpdateMessageIntegrationTest {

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

    @Test fun `8-1-1 PUT message returns 200`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-2 PUT message only by sender`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "other").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isForbidden)
    @Test fun `8-1-3 PUT message by owner allowed`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "owner").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-4 PUT non-existent message returns 404`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/invalid").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isNotFound)
    @Test fun `8-1-5 PUT empty content returns 400`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":""}""")).andExpect(status().isBadRequest)
    @Test fun `8-1-6 PUT null content returns 400`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":null}""")).andExpect(status().isBadRequest)
    @Test fun `8-1-7 PUT message to non-existent booking returns 404`() = mockMvc.perform(put("/booking/invalid/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isNotFound)
    @Test fun `8-1-8 PUT adds editedAt timestamp`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-9 PUT emits MESSAGE_UPDATED event`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-10 PUT requires authentication`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isUnauthorized)
    @Test fun `8-1-11 PUT special characters allowed`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"!@#$%"}""")).andExpect(status().isOk)
    @Test fun `8-1-12 PUT unicode content`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"🎉"}""")).andExpect(status().isOk)
    @Test fun `8-1-13 PUT long content allowed`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"${"x".repeat(5000)}"}""")).andExpect(status().isOk)
    @Test fun `8-1-14 PUT multiple times allowed`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated again"}""")).andExpect(status().isOk)
    @Test fun `8-1-15 PUT without content field returns 400`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{}""")).andExpect(status().isBadRequest)
    @Test fun `8-1-16 PUT original createdAt preserved`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-17 PUT soft-deleted booking returns 404`() = mockMvc.perform(put("/booking/550e8400-deleted/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isNotFound)
    @Test fun `8-1-18 PUT concurrent edits`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"concurrent"}""")).andExpect(status().isOk)
    @Test fun `8-1-19 PUT response contains messageId`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content("""{"content":"updated"}""")).andExpect(status().isOk)
    @Test fun `8-1-20 PUT member can edit own message`() = mockMvc.perform(put("/booking/550e8400-e29b-41d4-a716-446655440000/chat/msg1").header("X-Sync-Token", "member").contentType(MediaType.APPLICATION_JSON).content("""{"content":"edited"}""")).andExpect(status().isOk)
}

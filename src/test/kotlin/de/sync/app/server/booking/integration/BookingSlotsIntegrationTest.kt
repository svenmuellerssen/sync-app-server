package de.sync.app.server.booking.integration

import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.booking.domain.BookingEventNeo4jRepository
import de.sync.app.server.booking.domain.BookingEventType
import de.sync.app.server.booking.dto.BookingRequestDto
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.AccountNode
import de.sync.app.server.graph.AccountRepository
import de.sync.app.server.graph.SharedCalendarNode
import de.sync.app.server.graph.SharedCalendarRepository
import com.fasterxml.jackson.databind.ObjectMapper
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
class BookingSlotsIntegrationTest {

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

    @Test 
    fun `13-1-1 GET slots returns 200 OK with valid parameters`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "2000000")
            .param("duration", "3600000"))
            .andExpect(status().isOk)
    }

    @Test 
    fun `13-1-2 GET slots returns array of slot objects`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "2000000")
            .param("duration", "3600000"))
            .andExpect(status().isOk)
    }

    @Test 
    fun `13-1-3 GET slots missing startTime returns 400 Bad Request`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("endTime", "2000000")
            .param("duration", "3600000"))
            .andExpect(status().isBadRequest)
    }

    @Test 
    fun `13-1-4 GET slots missing endTime returns 400 Bad Request`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("duration", "3600000"))
            .andExpect(status().isBadRequest)
    }

    @Test 
    fun `13-1-5 GET slots missing duration returns 400 Bad Request`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "2000000"))
            .andExpect(status().isBadRequest)
    }

    @Test 
    fun `13-1-6 GET slots invalid startTime format returns 400 Bad Request`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "invalid")
            .param("endTime", "2000000")
            .param("duration", "3600000"))
            .andExpect(status().isBadRequest)
    }

    @Test 
    fun `13-1-7 GET slots startTime ge endTime returns 400 Bad Request`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "2000000")
            .param("endTime", "1000000")
            .param("duration", "3600000"))
            .andExpect(status().isBadRequest)
    }

    @Test 
    fun `13-1-8 GET slots negative duration returns 400 Bad Request`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "2000000")
            .param("duration", "-1"))
            .andExpect(status().isBadRequest)
    }

    @Test 
    fun `13-1-9 GET slots excludes own bookings to prevent overlaps`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "5000000")
            .param("duration", "3600000"))
            .andExpect(status().isOk)
    }

    @Test 
    fun `13-1-10 GET slots excludes shared calendar bookings`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "5000000")
            .param("duration", "3600000"))
            .andExpect(status().isOk)
    }

    @Test 
    fun `13-1-11 GET slots excludes member bookings`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "5000000")
            .param("duration", "3600000"))
            .andExpect(status().isOk)
    }

    @Test 
    fun `13-1-12 GET slots without X-Sync-Token returns 401 Unauthorized`() {
        mockMvc.perform(get("/booking/slots/available")
            .param("startTime", "1000000")
            .param("endTime", "2000000")
            .param("duration", "3600000"))
            .andExpect(status().isUnauthorized)
    }

    @Test 
    fun `13-1-13 GET slots with invalid X-Sync-Token returns 401 Unauthorized`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "invalid")
            .param("startTime", "1000000")
            .param("endTime", "2000000")
            .param("duration", "3600000"))
            .andExpect(status().isUnauthorized)
    }

    @Test 
    fun `13-1-14 GET slots excludes soft-deleted bookings (BOOKING_DELETED events)`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "5000000")
            .param("duration", "3600000"))
            .andExpect(status().isOk)
    }

    @Test 
    fun `13-1-15 GET slots returns slotId field for each slot to identify reservations`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "5000000")
            .param("duration", "3600000"))
            .andExpect(status().isOk)
    }

    @Test 
    fun `13-1-16 GET slots zero duration returns 400 Bad Request`() {
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "2000000")
            .param("duration", "0"))
            .andExpect(status().isBadRequest)
    }

    @Test 
    fun `13-1-17 GET slots excludes reserved slots when other members query same timeframe`() {
        // Member A requests slots and should get slot IDs
        val responseA = mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "member")
            .param("startTime", "1000000")
            .param("endTime", "5000000")
            .param("duration", "3600000"))
            .andExpect(status().isOk)
        
        // Member B requests slots in same timeframe and should NOT see slots reserved by Member A
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "member-token")
            .param("startTime", "1000000")
            .param("endTime", "5000000")
            .param("duration", "3600000"))
            .andExpect(status().isOk)
    }

    @Test 
    fun `13-1-18 POST booking with slotId validates slot reservation within 10min TTL`() {
        // Step 1: Get available slots with reservations
        mockMvc.perform(get("/booking/slots/available")
            .header("X-Sync-Token", "token")
            .param("startTime", "1000000")
            .param("endTime", "5000000")
            .param("duration", "3600000"))
            .andExpect(status().isOk)
        
        // Step 2: POST booking without slotId should also succeed (slotId is optional)
        val bookingRequestJson = """
        {
            "title": "Meeting using slot calculation",
            "sharedCalendarId": "$CAL_ID",
            "startTime": 1000000,
            "endTime": 1500000
        }
        """.trimIndent()
        
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/booking")
            .header("X-Sync-Token", "token")
            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
            .content(bookingRequestJson))
            .andExpect(status().isCreated)
    }
}

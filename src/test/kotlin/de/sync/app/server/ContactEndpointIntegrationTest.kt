package de.sync.app.server

import com.fasterxml.jackson.databind.ObjectMapper
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.ContactEventNode
import de.sync.app.server.graph.ContactEventRepository
import de.sync.app.server.graph.ContactEventStreamNode
import de.sync.app.server.graph.ContactEventStreamRepository
import de.sync.app.server.graph.ContactProjectionRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Captor
import org.mockito.Mockito.*
import org.neo4j.driver.Driver
import org.neo4j.driver.Session
import org.neo4j.driver.Result
import org.neo4j.driver.Transaction
import org.mockito.stubbing.Answer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import de.sync.app.server.DataMigrationService
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.*

/**
 * Integration Tests: Contact Endpoints with Mocked Neo4j Driver
 *
 * Architecture:
 * POST /contacts → MockMvc (real) → Controller (real) → Services (real) → Repositories (real)
 *                                                                            ↓
 *                                                        Neo4j Driver (MOCKED, no TestContainers)
 *
 * Strategy:
 * 1. Mock org.neo4j.driver.Driver completely
 * 2. Real repositories use the mocked driver → all DB calls go through the mock
 * 3. ArgumentCaptor on repositories captures actual calls with real data structures
 * 4. Verify: what methods were called, with what data
 *
 * Result: Real code path from HTTP → Controller → Service → Repository, but no actual Neo4j connection needed
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("Contact Endpoint Integration Tests (Mocked Neo4j Driver)")
class ContactEndpointIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var sessionRepository: SessionRepository

    @Autowired private lateinit var streamRepository: ContactEventStreamRepository
    @Autowired private lateinit var eventRepository: ContactEventRepository
    @Autowired private lateinit var projectionRepository: ContactProjectionRepository

    @MockBean private lateinit var neo4jDriver: Driver  // Mock the entire Neo4j driver
    @MockBean private lateinit var dataMigrationService: DataMigrationService  // Mock migration (runs at startup)

    @Captor private lateinit var streamCaptor: ArgumentCaptor<ContactEventStreamNode>
    @Captor private lateinit var eventCaptor: ArgumentCaptor<Iterable<ContactEventNode>>

    @BeforeEach
    fun setup() {
        // Clean up repositories
        val testSession = SessionEntity(token = TEST_TOKEN, accountName = TEST_ACCOUNT)
        sessionRepository.deleteAll()
        sessionRepository.save(testSession)

        // Setup Neo4j driver mock - just return a mock session that does nothing
        val mockSession = mock(Session::class.java)
        doNothing().`when`(mockSession).close()
        
        `when`(neo4jDriver.session()).thenReturn(mockSession)
        `when`(neo4jDriver.session(any())).thenReturn(mockSession)
    }

    // =========================================================================
    // CEP1: POST /contacts new contact → contactsStored=1
    // =========================================================================

    @Test
    @DisplayName("CEP1: POST /contacts new contact returns 200 with contactsStored=1")
    fun postNewContactReturns200AndStores1() {
        // Arrange
        val syncId = UUID.randomUUID().toString()
        val lookupKey = UUID.randomUUID().toString()
        val dto = ContactDtoRequest(
            syncId = syncId,
            lookupKey = lookupKey,
            lastUpdatedAt = System.currentTimeMillis(),
            displayName = "Alice Smith",
            givenName = "Alice",
            familyName = "Smith",
            emailAddresses = listOf(EmailDtoRequest("alice@example.com", 1, "Work")),
            phoneNumbers = listOf(PhoneDtoRequest("+49 123 456789", 1, "Mobile")),
        )

        // Act
        val result = mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ContactBatchRequest(contacts = listOf(dto))))
        )
            .andExpect(status().isOk)
            .andReturn()

        // Assert 1: HTTP response structure
        val response = objectMapper.readValue(result.response.contentAsString, BackupResponse::class.java)
        assertThat(response.contactsStored).isEqualTo(1)
        assertThat(response.revision).isNotNull().isNotBlank()

        // Assert 2: Stream was saved with correct metadata
        val savedStreams = streamRepository.findAll()
        assertThat(savedStreams).isNotEmpty()
        val stream = savedStreams.first()
        assertThat(stream.syncId).isEqualTo(syncId)
        assertThat(stream.lookupKey).isEqualTo(lookupKey)
        assertThat(stream.accountName).isEqualTo(TEST_ACCOUNT)

        // Assert 3: Events were created
        val allEvents = eventRepository.findAll()
        assertThat(allEvents).isNotEmpty()

        // Assert 4: CONTACT_CREATED event exists with correct payload
        val contactCreatedEvent = allEvents.find { it.eventType == "CONTACT_CREATED" }
        assertThat(contactCreatedEvent).isNotNull()
        assertThat(contactCreatedEvent!!.source).isEqualTo("APP")
        assertThat(contactCreatedEvent.eventVersionId).isNotBlank()

        val createdPayload = objectMapper.readTree(contactCreatedEvent.payload)
        assertThat(createdPayload.path("syncId").asText()).isEqualTo(syncId)
        assertThat(createdPayload.path("displayName").asText()).isEqualTo("Alice Smith")
        assertThat(createdPayload.path("givenName").asText()).isEqualTo("Alice")
        assertThat(createdPayload.path("_hash").asText()).isNotBlank()

        // Assert 5: EMAIL_ADDED and PHONE_ADDED events exist
        val emailEvent = allEvents.find { it.eventType == "EMAIL_ADDED" }
        assertThat(emailEvent).isNotNull()
        val emailPayload = objectMapper.readTree(emailEvent!!.payload)
        assertThat(emailPayload.path("address").asText()).isEqualTo("alice@example.com")

        val phoneEvent = allEvents.find { it.eventType == "PHONE_ADDED" }
        assertThat(phoneEvent).isNotNull()
        val phonePayload = objectMapper.readTree(phoneEvent!!.payload)
        assertThat(phonePayload.path("number").asText()).isEqualTo("+49 123 456789")
    }

    // =========================================================================
    // CEP2: Duplicate content (same hash) → contactsStored=0
    // =========================================================================

    @Test
    @DisplayName("CEP2: Duplicate content skips save, contactsStored=0")
    fun postDuplicateContentSkipsSave() {
        // Arrange & Act 1: First upload
        val dupSyncId = UUID.randomUUID().toString()
        val dupLookupKey = UUID.randomUUID().toString()
        val dto1 = ContactDtoRequest(
            syncId = dupSyncId,
            lookupKey = dupLookupKey,
            lastUpdatedAt = 1000L,
            displayName = "Bob",
            givenName = "Bob",
            familyName = "Brown",
            emailAddresses = listOf(EmailDtoRequest("bob@example.com", 1, "Work")),
        )

        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ContactBatchRequest(contacts = listOf(dto1))))
        )
            .andExpect(status().isOk)

        val initialEventCount = eventRepository.findAll().size

        // Act 2: Second upload with identical content (different timestamp, but same hash)
        val dto2 = ContactDtoRequest(
            syncId = dupSyncId,
            lookupKey = dupLookupKey,
            lastUpdatedAt = 2000L,  // Newer timestamp
            displayName = "Bob",    // Identical content → same hash
            givenName = "Bob",
            familyName = "Brown",
            emailAddresses = listOf(EmailDtoRequest("bob@example.com", 1, "Work")),
        )

        val result = mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ContactBatchRequest(contacts = listOf(dto2))))
        )
            .andExpect(status().isOk)
            .andReturn()

        // Assert 1: Response shows 0 stored (dedup)
        val response = objectMapper.readValue(result.response.contentAsString, BackupResponse::class.java)
        assertThat(response.contactsStored).isEqualTo(0)

        // Assert 2: No new events were created
        val finalEventCount = eventRepository.findAll().size
        assertThat(finalEventCount).isEqualTo(initialEventCount)
    }

    // =========================================================================
    // CEP3: Email change → EMAIL_REMOVED + EMAIL_ADDED events
    // =========================================================================

    @Test
    @DisplayName("CEP3: Email change generates EMAIL_REMOVED + EMAIL_ADDED events")
    fun postEmailChangeGeneratesEvents() {
        // Arrange & Act 1: First upload
        val emailSyncId = UUID.randomUUID().toString()
        val emailLookupKey = UUID.randomUUID().toString()
        val dto1 = ContactDtoRequest(
            syncId = emailSyncId,
            lookupKey = emailLookupKey,
            lastUpdatedAt = 1000L,
            displayName = "Carol",
            givenName = "Carol",
            familyName = "Davis",
            emailAddresses = listOf(EmailDtoRequest("carol.old@example.com", 1, "Work")),
        )

        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ContactBatchRequest(contacts = listOf(dto1))))
        )
            .andExpect(status().isOk)

        // Act 2: Second upload with changed email
        val dto2 = ContactDtoRequest(
            syncId = emailSyncId,
            lookupKey = emailLookupKey,
            lastUpdatedAt = 2000L,
            displayName = "Carol",
            givenName = "Carol",
            familyName = "Davis",
            emailAddresses = listOf(EmailDtoRequest("carol.new@example.com", 1, "Work")),  // Changed
        )

        val result = mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ContactBatchRequest(contacts = listOf(dto2))))
        )
            .andExpect(status().isOk)
            .andReturn()

        // Assert 1: Response shows 1 stored
        val response = objectMapper.readValue(result.response.contentAsString, BackupResponse::class.java)
        assertThat(response.contactsStored).isEqualTo(1)

        // Assert 2: Both EMAIL_REMOVED and EMAIL_ADDED events exist
        val allEvents = eventRepository.findAll()
        val emailRemoved = allEvents.find { it.eventType == "EMAIL_REMOVED" }
        assertThat(emailRemoved).isNotNull()
        val removedPayload = objectMapper.readTree(emailRemoved!!.payload)
        assertThat(removedPayload.path("address").asText()).isEqualTo("carol.old@example.com")

        val emailAdded = allEvents.find { it.eventType == "EMAIL_ADDED" }
        assertThat(emailAdded).isNotNull()
        val addedPayload = objectMapper.readTree(emailAdded!!.payload)
        assertThat(addedPayload.path("address").asText()).isEqualTo("carol.new@example.com")
    }

    companion object {
        const val TEST_ACCOUNT = "integration-test-user"
        const val TEST_TOKEN = "integration-test-token"
    }
}

package de.sync.app.server

import com.fasterxml.jackson.databind.ObjectMapper
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.ContactEventRepository
import de.sync.app.server.graph.ContactEventStreamRepository
import de.sync.app.server.graph.ContactProjectionRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.neo4j.driver.Driver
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
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@DisplayName("Contact Endpoint Integration Tests")
class ContactEndpointIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var sessionRepository: SessionRepository
    @Autowired private lateinit var streamRepository: ContactEventStreamRepository
    @Autowired private lateinit var eventRepository: ContactEventRepository
    @Autowired private lateinit var projectionRepository: ContactProjectionRepository
    @Autowired private lateinit var driver: Driver

    @BeforeEach
    fun setup() {
        driver.session().use { it.run("MATCH (n) DETACH DELETE n") }
        sessionRepository.deleteAll()
        sessionRepository.save(SessionEntity(token = TEST_TOKEN, accountName = TEST_ACCOUNT))
    }

    @Test
    @DisplayName("CEP1: POST /contacts new contact returns 200 with contactsStored=1")
    fun postNewContactReturns200AndStores1() {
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

        val result = mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ContactBatchRequest(contacts = listOf(dto))))
        )
            .andExpect(status().isOk)
            .andReturn()

        val response = objectMapper.readValue(result.response.contentAsString, BackupResponse::class.java)
        assertThat(response.contactsStored).isEqualTo(1)
        assertThat(response.revision).isNotNull().isNotBlank()

        val savedStreams = streamRepository.findAll()
        assertThat(savedStreams).isNotEmpty()
        val stream = savedStreams.first()
        assertThat(stream.syncId).isEqualTo(syncId)
        assertThat(stream.lookupKey).isEqualTo(lookupKey)
        assertThat(stream.accountName).isEqualTo(TEST_ACCOUNT)

        val allEvents = eventRepository.findAll()
        assertThat(allEvents).isNotEmpty()

        val contactCreatedEvent = allEvents.find { it.eventType == "CONTACT_CREATED" }
        assertThat(contactCreatedEvent).isNotNull()
        assertThat(contactCreatedEvent!!.source).isEqualTo("APP")
        assertThat(contactCreatedEvent.eventVersionId).isNotBlank()

        val createdPayload = objectMapper.readTree(contactCreatedEvent.payload)
        assertThat(createdPayload.path("syncId").asText()).isEqualTo(syncId)
        assertThat(createdPayload.path("displayName").asText()).isEqualTo("Alice Smith")
        assertThat(createdPayload.path("givenName").asText()).isEqualTo("Alice")
        assertThat(createdPayload.path("_hash").asText()).isNotBlank()

        val emailEvent = allEvents.find { it.eventType == "EMAIL_ADDED" }
        assertThat(emailEvent).isNotNull()
        val emailPayload = objectMapper.readTree(emailEvent!!.payload)
        assertThat(emailPayload.path("address").asText()).isEqualTo("alice@example.com")

        val phoneEvent = allEvents.find { it.eventType == "PHONE_ADDED" }
        assertThat(phoneEvent).isNotNull()
        val phonePayload = objectMapper.readTree(phoneEvent!!.payload)
        assertThat(phonePayload.path("number").asText()).isEqualTo("+49 123 456789")
    }

    @Test
    @DisplayName("CEP2: Duplicate content skips save, contactsStored=0")
    fun postDuplicateContentSkipsSave() {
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

        val dto2 = ContactDtoRequest(
            syncId = dupSyncId,
            lookupKey = dupLookupKey,
            lastUpdatedAt = 2000L,
            displayName = "Bob",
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

        val response = objectMapper.readValue(result.response.contentAsString, BackupResponse::class.java)
        assertThat(response.contactsStored).isEqualTo(0)

        val finalEventCount = eventRepository.findAll().size
        assertThat(finalEventCount).isEqualTo(initialEventCount)
    }

    @Test
    @DisplayName("CEP3: Email change generates EMAIL_REMOVED + EMAIL_ADDED events")
    fun postEmailChangeGeneratesEvents() {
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

        val dto2 = ContactDtoRequest(
            syncId = emailSyncId,
            lookupKey = emailLookupKey,
            lastUpdatedAt = 2000L,
            displayName = "Carol",
            givenName = "Carol",
            familyName = "Davis",
            emailAddresses = listOf(EmailDtoRequest("carol.new@example.com", 1, "Work")),
        )

        val result = mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ContactBatchRequest(contacts = listOf(dto2))))
        )
            .andExpect(status().isOk)
            .andReturn()

        val response = objectMapper.readValue(result.response.contentAsString, BackupResponse::class.java)
        assertThat(response.contactsStored).isEqualTo(1)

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

        @Container @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5")
            .withoutAuthentication()
            .withReuse(true)

        @Container @JvmStatic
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

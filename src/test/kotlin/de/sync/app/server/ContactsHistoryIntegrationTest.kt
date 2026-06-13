package de.sync.app.server

import com.fasterxml.jackson.databind.ObjectMapper
import de.sync.app.server.ContactDtoRequest
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.ContactEventService
import de.sync.app.server.graph.ContactProjectionRepository
import de.sync.app.server.graph.ContactEventStreamRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.neo4j.driver.Driver
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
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

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ContactsHistoryIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
    @Autowired private lateinit var contactEventService: ContactEventService
    @Autowired private lateinit var projectionRepository: ContactProjectionRepository
    @Autowired private lateinit var streamRepository: ContactEventStreamRepository
    @Autowired private lateinit var sessionRepository: SessionRepository
    @Autowired private lateinit var driver: Driver

    @MockBean private lateinit var slotService: SlotService

    @BeforeEach
    fun setup() {
        driver.session().use { it.run("MATCH (n) DETACH DELETE n") }
        sessionRepository.deleteAll()
        sessionRepository.save(SessionEntity(token = TEST_TOKEN, accountName = TEST_ACCOUNT))
    }

    @Test
    fun `should project latest contact state from event stream when a contact is updated`() {
        val firstUpload = ContactBatchRequest(
            contacts = listOf(
                ContactDtoRequest(
                    syncId = "sync-1",
                    lookupKey = "lk-1",
                    lastUpdatedAt = 100L,
                    displayName = "Old Name",
                )
            )
        )

        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(firstUpload))
        )
            .andExpect(status().isOk)

        val secondUpload = ContactBatchRequest(
            contacts = listOf(
                ContactDtoRequest(
                    syncId = "sync-1",
                    lookupKey = "lk-1",
                    lastUpdatedAt = 200L,
                    displayName = "New Name",
                )
            )
        )
        mockMvc.perform(
            post("/contacts")
                .header("X-Sync-Token", TEST_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(secondUpload))
        )
            .andExpect(status().isOk)

        val active = projectionRepository.findAllActiveByAccountName(TEST_ACCOUNT)
        assertThat(active).hasSize(1)
        assertThat(active.single().displayName).isEqualTo("New Name")
        val stream = streamRepository.findByAccountNameAndSyncId(TEST_ACCOUNT, "sync-1")
        assertThat(stream).isNotNull
        assertThat(stream!!.eventCount).isGreaterThanOrEqualTo(2)
    }

    @Test
    fun `should return only requesting account contacts when loading by syncId list`() {
        // Create contact for TEST_ACCOUNT (Alice)
        contactEventService.upsertContact(
            ContactDtoRequest(
                syncId = "shared-sync",
                lookupKey = "lk-alice",
                displayName = "Alice",
                lastUpdatedAt = 100L
            ),
            accountName = TEST_ACCOUNT
        )

        // Create contact for "bob" account (Bob)
        contactEventService.upsertContact(
            ContactDtoRequest(
                syncId = "shared-sync",
                lookupKey = "lk-bob",
                displayName = "Bob",
                lastUpdatedAt = 200L
            ),
            accountName = "bob"
        )

        // Query only TEST_ACCOUNT contacts
        val result = projectionRepository.findAllActiveByAccountName(TEST_ACCOUNT)
        assertThat(result).hasSize(1)
        assertThat(result.single().accountName).isEqualTo(TEST_ACCOUNT)
        assertThat(result.single().displayName).isEqualTo("Alice")
    }

    companion object {
        const val TEST_ACCOUNT = "testuser"
        const val TEST_TOKEN = "test-token"

        @Container @JvmStatic
        val neo4j: Neo4jContainer<*> = Neo4jContainer("neo4j:5")
            .withoutAuthentication()

        @Container @JvmStatic
        val redis: GenericContainer<*> = GenericContainer("redis:7-alpine")
            .withExposedPorts(6379)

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

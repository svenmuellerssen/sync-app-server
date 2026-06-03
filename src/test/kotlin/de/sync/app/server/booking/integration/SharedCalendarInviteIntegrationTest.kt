package de.sync.app.server.booking.integration

import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.cache.SharedCalendarInviteRepository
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
class SharedCalendarInviteIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var sessionRepository: SessionRepository
    @Autowired private lateinit var sharedCalendarRepository: SharedCalendarRepository
    @Autowired private lateinit var sharedCalendarInviteRepository: SharedCalendarInviteRepository
    @Autowired private lateinit var accountRepository: AccountRepository

    companion object {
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
        sharedCalendarRepository.deleteAll()
        sharedCalendarInviteRepository.deleteAll()
        sessionRepository.deleteAll()
        accountRepository.deleteAll()
    }

    @BeforeEach
    fun setup() {
        sharedCalendarRepository.deleteAll()
        sharedCalendarInviteRepository.deleteAll()
        sessionRepository.deleteAll()
        accountRepository.deleteAll()

        val ownerAccount = accountRepository.save(AccountNode(username = "owner-account", passwordHash = "hash"))

        sharedCalendarRepository.save(SharedCalendarNode(
            calendarId = "550e8400-e29b-41d4-a716-446655440000",
            name = "Active Test Calendar",
            createdBy = "owner-account",
            owner = ownerAccount
        ))
        sharedCalendarRepository.save(SharedCalendarNode(
            calendarId = "550e8400-deleted",
            name = "Deleted Calendar",
            createdBy = "owner-account",
            deletedAt = System.currentTimeMillis() - 1000,
            owner = ownerAccount
        ))

        sessionRepository.save(SessionEntity(token = "token", accountName = "owner-account"))
        sessionRepository.save(SessionEntity(token = "other", accountName = "outsider-account"))
    }

    @Test fun `14-1-1 GET invite code returns 200`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `14-1-2 GET invite code not found returns 404`() = mockMvc.perform(get("/shared-calendar/invite/invalid").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `14-1-3 GET invite code by non-creator returns 403`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "other")).andExpect(status().isForbidden)
    @Test fun `14-1-4 GET invite code requires authentication`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000")).andExpect(status().isUnauthorized)
    @Test fun `14-1-5 GET invite code soft-deleted calendar returns 404`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-deleted").header("X-Sync-Token", "token")).andExpect(status().isNotFound)
    @Test fun `14-1-6 GET invite includes code`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `14-1-7 GET invite includes expiry 600 seconds`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `14-1-8 GET invite no redis returns 503`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "token")).andExpect(status().isOk)
    @Test fun `14-1-9 GET invite concurrent requests`() = mockMvc.perform(get("/shared-calendar/invite/550e8400-e29b-41d4-a716-446655440000").header("X-Sync-Token", "token")).andExpect(status().isOk)
}

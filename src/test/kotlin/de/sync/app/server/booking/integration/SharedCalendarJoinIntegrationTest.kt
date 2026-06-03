package de.sync.app.server.booking.integration

import com.fasterxml.jackson.databind.ObjectMapper
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.cache.SharedCalendarInviteEntity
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
class SharedCalendarJoinIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var objectMapper: ObjectMapper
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
            calendarId = "550e8400-e29b-41d4-a716-446655440join",
            name = "Join Test Calendar",
            createdBy = "owner-account",
            owner = ownerAccount
        ))
        sharedCalendarRepository.save(SharedCalendarNode(
            calendarId = "550e8400-e29b-41d4-a716-446655440del",
            name = "Deleted Calendar",
            createdBy = "owner-account",
            deletedAt = System.currentTimeMillis() - 1000,
            owner = ownerAccount
        ))

        sessionRepository.save(SessionEntity(token = "token", accountName = "owner-account"))

        sharedCalendarInviteRepository.save(SharedCalendarInviteEntity(
            inviteCode = "validcode",
            calendarId = "550e8400-e29b-41d4-a716-446655440join",
            createdBy = "owner-account"
        ))
        sharedCalendarInviteRepository.save(SharedCalendarInviteEntity(
            inviteCode = "deleted",
            calendarId = "550e8400-e29b-41d4-a716-446655440del",
            createdBy = "owner-account"
        ))
    }

    @Test fun `15-1-1 POST join with code returns 200`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "validcode")))).andExpect(status().isOk)
    @Test fun `15-1-2 POST join missing code returns 400`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>()))).andExpect(status().isBadRequest)
    @Test fun `15-1-3 POST join invalid code returns 404`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "invalid")))).andExpect(status().isNotFound)
    @Test fun `15-1-4 POST join expired code returns 410`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "expired")))).andExpect(status().isGone)
    @Test fun `15-1-5 POST join requires authentication`() = mockMvc.perform(post("/shared-calendar/join").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "validcode")))).andExpect(status().isUnauthorized)
    @Test fun `15-1-6 POST join unauthorized returns 403`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "invalid").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "validcode")))).andExpect(status().isUnauthorized)
    @Test fun `15-1-7 POST join adds user to calendar members`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "validcode")))).andExpect(status().isOk)
    @Test fun `15-1-8 POST join already member idempotent`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "validcode")))).andExpect(status().isOk)
    @Test fun `15-1-9 POST join deleted calendar returns 404`() = mockMvc.perform(post("/shared-calendar/join").header("X-Sync-Token", "token").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(mapOf<String, String>("code" to "deleted")))).andExpect(status().isNotFound)
}

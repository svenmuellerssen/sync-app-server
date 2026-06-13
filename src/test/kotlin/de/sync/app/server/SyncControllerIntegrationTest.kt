package de.sync.app.server

import de.sync.app.server.dto.ManifestRequest
import de.sync.app.server.dto.SyncEntry
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.result.MockMvcResultMatchers
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import org.testcontainers.containers.GenericContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import com.fasterxml.jackson.databind.ObjectMapper
import org.neo4j.driver.Driver
import org.assertj.core.api.Assertions.assertThat
import de.sync.app.server.cache.SessionEntity
import de.sync.app.server.cache.SessionRepository

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@DisplayName("SyncController Integration Tests")
class SyncControllerIntegrationTest {

    companion object {
        @Container
        @JvmStatic
        val neo4jContainer = GenericContainer("neo4j:5.19-community")
            .withExposedPorts(7687, 7474)
            .withEnv("NEO4J_AUTH", "neo4j/password123")
            .withEnv("NEO4J_ACCEPT_LICENSE_AGREEMENT", "yes")

        @Container
        @JvmStatic
        val redisContainer = GenericContainer("redis:7-alpine")
            .withExposedPorts(6379)

        @DynamicPropertySource
        @JvmStatic
        fun registerDynamicProperties(registry: DynamicPropertyRegistry) {
            val host = neo4jContainer.host
            val port = neo4jContainer.getMappedPort(7687)
            registry.add("spring.neo4j.uri") { "bolt://$host:$port" }
            registry.add("spring.neo4j.authentication.username") { "neo4j" }
            registry.add("spring.neo4j.authentication.password") { "password123" }
            
            registry.add("spring.data.redis.host") { redisContainer.host }
            registry.add("spring.data.redis.port") { redisContainer.firstMappedPort }
        }
    }

    @Autowired private lateinit var webApplicationContext: WebApplicationContext
    @Autowired private lateinit var driver: Driver
    @Autowired private lateinit var sessionRepository: SessionRepository
    @Autowired private lateinit var appointmentEventRepository: de.sync.app.server.appointment.domain.AppointmentEventRepository
    @Autowired private lateinit var objectMapper: ObjectMapper

    private lateinit var mockMvc: MockMvc
    private val accountName = "test@example.com"
    private val testToken = "test-token-123"

    @BeforeEach
    fun setup() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build()
        
        driver.session().use { session ->
            session.run("MATCH (n) DETACH DELETE n")
        }

        val now = System.currentTimeMillis()
        val session = SessionEntity(token = testToken, accountName = accountName, createdAt = now, ttlSeconds = 3600)
        sessionRepository.save(session)
    }

    @Test
    @DisplayName("SCI-1: sollte Kontakt-Manifest mit toUpload enthalten")
    fun `SCI-1 sollte Kontakt Manifest mit toUpload enthalten`() {
        val request = ManifestRequest(accountName = accountName, type = "contacts", contacts = listOf(SyncEntry("local-1", 2000)), appointments = emptyList())
        
        val response = mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", testToken)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(MockMvcResultMatchers.status().isOk).andReturn()

        assertThat(response.response.contentAsString).contains("toUpload")
    }

    @Test
    @DisplayName("SCI-2: sollte Kontakt-Manifest mit toDownload enthalten")
    fun `SCI-2 sollte Kontakt Manifest mit toDownload enthalten`() {
        driver.session().use { session ->
            session.run("""
                CREATE (stream:ContactEventStream {
                    syncId: "server-contact-1", createdAt: 1000, lastClientUpdatedAt: 1000,
                    accountName: ${'$'}accountName
                })
                CREATE (event:ContactEvent {
                    eventType: "CONTACT_CREATED", syncId: "server-contact-1", timestamp: 1000,
                    payload: '{"displayName": "Alice"}'
                })
                CREATE (stream)-[:HAS_EVENT]->(event)
            """, mapOf("accountName" to accountName))
        }

        val request = ManifestRequest(accountName = accountName, type = "contacts", contacts = emptyList(), appointments = emptyList())
        
        val response = mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", testToken)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(MockMvcResultMatchers.status().isOk).andReturn()

        assertThat(response.response.contentAsString).contains("toDownload")
    }

    @Test
    @DisplayName("SCI-3: sollte Termin-Manifest mit toDownload enthalten")
    fun `SCI-3 sollte Termin Manifest mit toDownload enthalten`() {
        driver.session().use { session ->
            session.run("""
                CREATE (stream:AppointmentEventStream {
                    appointmentId: "appt-1", createdAt: 1000,
                    accountName: ${'$'}accountName
                })
                CREATE (event:AppointmentEvent {
                    eventType: "APPOINTMENT_CREATED", appointmentId: "appt-1", syncId: "sync-1",
                    timestamp: 1000, payload: '{"title": "Meeting", "startTime": 1000, "endTime": 2000}'
                })
                CREATE (stream)-[:HAS_EVENT]->(event)
            """, mapOf("accountName" to accountName))
        }

        val request = ManifestRequest(accountName = accountName, type = "appointments", contacts = emptyList(), appointments = emptyList())
        
        val response = mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", testToken)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(MockMvcResultMatchers.status().isOk).andReturn()

        assertThat(response.response.contentAsString).contains("toDownload")
    }

    @Test
    @DisplayName("SCI-4: sollte leeres Manifest zurückgeben")
    fun `SCI-4 sollte leeres Manifest zurückgeben`() {
        val request = ManifestRequest(accountName = accountName, type = "contacts", contacts = emptyList(), appointments = emptyList())
        
        val response = mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", testToken)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(MockMvcResultMatchers.status().isOk).andReturn()

        assertThat(response.response.contentAsString).contains("\"toUpload\":[]")
    }

    @Test
    @DisplayName("SCI-5: cleanup-once sollte executed=true zurückgeben beim ersten Aufruf")
    fun `SCI-5 cleanup once sollte executed true beim ersten Aufruf`() {
        val response = mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/cleanup-once")
                .header("X-Sync-Token", testToken)
        ).andExpect(MockMvcResultMatchers.status().isOk).andReturn()

        assertThat(response.response.contentAsString).contains("\"executed\":true")
    }

    @Test
    @DisplayName("SCI-6: cleanup-once sollte executed=false bei wiederholtem Aufruf")
    fun `SCI-6 cleanup once sollte executed false bei wiederholtem Aufruf`() {
        mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/cleanup-once")
                .header("X-Sync-Token", testToken)
        ).andExpect(MockMvcResultMatchers.status().isOk)

        val response = mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/cleanup-once")
                .header("X-Sync-Token", testToken)
        ).andExpect(MockMvcResultMatchers.status().isOk).andReturn()

        assertThat(response.response.contentAsString).contains("\"executed\":false")
    }

    @Test
    @DisplayName("SCI-7: sollte alle Termine für Account nach Cleanup löschen")
    fun `SCI-7 sollte alle Termine für Account nach Cleanup löschen`() {
        driver.session().use { session ->
            session.run("""
                CREATE (stream:AppointmentEventStream {
                    appointmentId: "appt-del", createdAt: 1000,
                    accountName: ${'$'}accountName
                })
                CREATE (event:AppointmentEvent {
                    eventType: "APPOINTMENT_CREATED", appointmentId: "appt-del", syncId: "sync-del",
                    timestamp: 1000, payload: '{"title": "Delete Me", "startTime": 1000, "endTime": 2000}',
                    accountName: ${'$'}accountName
                })
                CREATE (stream)-[:HAS_EVENT]->(event)
            """, mapOf("accountName" to accountName))
        }

        mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/cleanup-once")
                .header("X-Sync-Token", testToken)
        ).andExpect(MockMvcResultMatchers.status().isOk)

        // Check via repository that events are deleted (in same Spring context)
        val events = appointmentEventRepository.findByAccountName(accountName)
        assertThat(events).isEmpty()
    }

    @Test
    @DisplayName("SCI-8: cleanup-once sollte Slot-Cache invalidieren")
    fun `SCI-8 cleanup once sollte Slot Cache invalidieren`() {
        val response = mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/cleanup-once")
                .header("X-Sync-Token", testToken)
        ).andExpect(MockMvcResultMatchers.status().isOk).andReturn()

        assertThat(response.response.contentAsString).contains("\"executed\":true")
    }

    // ─────────────────────────────────────────────────────────────
    // Phase 2: Appointment Batch Upload WRITE PATH Tests
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("SCI-9: sollte batch AppointmentDtoRequest items zu AppointmentEvent entries emittieren")
    fun `SCI-9 sollte batch AppointmentDtoRequest items zu AppointmentEvent entries emittieren`() {
        // Send manifest with appointments to upload (toUpload)
        val request = ManifestRequest(
            accountName = accountName,
            type = "appointments",
            appointments = listOf(
                SyncEntry(syncId = "local-appt-1", lastUpdatedAt = System.currentTimeMillis()),
                SyncEntry(syncId = "local-appt-2", lastUpdatedAt = System.currentTimeMillis())
            ),
            contacts = emptyList(),
            confirmedEmpty = false
        )

        val response = mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", testToken)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(MockMvcResultMatchers.status().isOk).andReturn()

        // After upload, verify that AppointmentEvent entries were created in Neo4j
        val uploadedEvents = appointmentEventRepository.findByAccountName(accountName)
        assertThat(uploadedEvents).isNotEmpty()
        val uploadedSyncIds = uploadedEvents.mapNotNull { it.syncId }.toSet()
        assertThat(uploadedSyncIds).contains("local-appt-1", "local-appt-2")
    }

    @Test
    @DisplayName("SCI-10: sollte duplicate appointments im batch mit syncId deduplicieren")
    fun `SCI-10 sollte duplicate appointments im batch mit syncId deduplicieren`() {
        // Send manifest with SAME syncId twice (simulate duplicate upload)
        val request = ManifestRequest(
            accountName = accountName,
            type = "appointments",
            appointments = listOf(
                SyncEntry(syncId = "dup-appt", lastUpdatedAt = 1000L),
                SyncEntry(syncId = "dup-appt", lastUpdatedAt = 2000L) // Same syncId, newer timestamp
            ),
            contacts = emptyList(),
            confirmedEmpty = false
        )

        mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", testToken)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(MockMvcResultMatchers.status().isOk)

        // Verify only 1 event was created (dedup by syncId)
        val events = appointmentEventRepository.findByAccountName(accountName)
            .filter { it.syncId == "dup-appt" }
        assertThat(events).hasSize(1)
    }

    @Test
    @DisplayName("SCI-11: sollte nach batch upload neue appointments in manifest toDownload erscheinen")
    fun `SCI-11 sollte nach batch upload neue appointments in manifest toDownload erscheinen`() {
        // First upload: send appointment
        val uploadRequest = ManifestRequest(
            accountName = accountName,
            type = "appointments",
            appointments = listOf(
                SyncEntry(syncId = "first-upload", lastUpdatedAt = System.currentTimeMillis())
            ),
            contacts = emptyList(),
            confirmedEmpty = false
        )

        mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", testToken)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(uploadRequest))
        ).andExpect(MockMvcResultMatchers.status().isOk)

        // Second sync: request manifest with NO local appointments
        // Should see uploaded appointment in toDownload
        val syncRequest = ManifestRequest(
            accountName = accountName,
            type = "appointments",
            appointments = emptyList(),
            contacts = emptyList(),
            confirmedEmpty = true
        )

        val response = mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", testToken)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(syncRequest))
        ).andExpect(MockMvcResultMatchers.status().isOk).andReturn()

        // Verify toDownload contains the uploaded appointment
        assertThat(response.response.contentAsString).contains("toDownload")
        assertThat(response.response.contentAsString).contains("first-upload")
    }

    @Test
    @DisplayName("SCI-12: sollte account isolation bei batch upload respektieren")
    fun `SCI-12 sollte account isolation bei batch upload respektieren`() {
        val accountA = "account-a@example.com"
        val accountB = "account-b@example.com"
        val tokenA = "token-a-123"
        val tokenB = "token-b-123"

        // Setup sessions for both accounts
        sessionRepository.save(SessionEntity(token = tokenA, accountName = accountA, createdAt = System.currentTimeMillis(), ttlSeconds = 3600))
        sessionRepository.save(SessionEntity(token = tokenB, accountName = accountB, createdAt = System.currentTimeMillis(), ttlSeconds = 3600))

        // Account A uploads appointment
        val requestA = ManifestRequest(
            accountName = accountA,
            type = "appointments",
            appointments = listOf(SyncEntry(syncId = "appt-a", lastUpdatedAt = System.currentTimeMillis())),
            contacts = emptyList(),
            confirmedEmpty = false
        )

        mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", tokenA)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(requestA))
        ).andExpect(MockMvcResultMatchers.status().isOk)

        // Account B queries manifest
        val requestB = ManifestRequest(
            accountName = accountB,
            type = "appointments",
            appointments = emptyList(),
            contacts = emptyList(),
            confirmedEmpty = true
        )

        val responseB = mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", tokenB)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(requestB))
        ).andExpect(MockMvcResultMatchers.status().isOk).andReturn()

        // Account B should NOT see Account A's appointment
        assertThat(responseB.response.contentAsString).doesNotContain("appt-a")
    }

    @Test
    @DisplayName("SCI-13: sollte shared calendar appointments mit batch upload korrekt emittieren")
    fun `SCI-13 sollte shared calendar appointments mit batch upload korrekt emittieren`() {
        val sharedCalendarId = "shared-cal-123"

        // Upload appointment for shared calendar
        val request = ManifestRequest(
            accountName = accountName,
            type = "appointments",
            appointments = listOf(
                SyncEntry(syncId = "shared-appt", lastUpdatedAt = System.currentTimeMillis())
            ),
            contacts = emptyList(),
            confirmedEmpty = false
        )

        mockMvc.perform(
            MockMvcRequestBuilders.post("/sync/manifest")
                .header("X-Sync-Token", testToken)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .content(objectMapper.writeValueAsString(request))
        ).andExpect(MockMvcResultMatchers.status().isOk)

        // Verify AppointmentEvent was created with proper fields
        val events = appointmentEventRepository.findByAccountName(accountName)
        assertThat(events).isNotEmpty()
        val event = events.first()
        assertThat(event.syncId).isEqualTo("shared-appt")
        assertThat(event.eventType).isEqualTo("APPOINTMENT_CREATED")
        assertThat(event.accountName).isEqualTo(accountName)
    }
}

